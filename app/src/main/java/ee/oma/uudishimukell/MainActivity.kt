suspend fun fetchUudishimuNews(): List<NewsItem> = withContext(Dispatchers.IO) {
    val doc = Jsoup.connect("https://www.stuudio.ee/uudishimu/")
        .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
        .followRedirects(true)
        .timeout(15_000)
        .get()

    val result = ArrayList<NewsItem>()
    val seenTitles = HashSet<String>()
    val timeRegex = Regex("""\b([ETKNRLP]?\d{1,2}:\d{2})\b""")

    // 1. Otsi uudised linkide kaudu (lubades stuudio.ee omi)
    for (link in doc.select("a")) {
        val title = link.text().trim()
        if (title.length < 15) continue
        if (title.contains("Soovid sama", ignoreCase = true)) continue
        if (title.contains("Virhe", ignoreCase = true)) continue
        if (!seenTitles.add(title)) continue

        var block = link.parent()
        var steps = 0
        while (block != null && steps < 3) {
            val txt = block.text()
            if (timeRegex.containsMatchIn(txt) && txt.length < 2000) break
            val nextParent = block.parent()
            if (nextParent == null || nextParent.text().length > 3000) break
            block = nextParent
            steps++
        }

        val fullText = block?.text()?.trim().orEmpty()
        val idx = fullText.indexOf(title)

        var meta = ""
        var summary = ""
        if (idx >= 0) {
            meta = fullText.substring(0, idx).trim().removeSuffix("H").trim()
            if (meta.length > 50) {
                val match = timeRegex.find(meta)
                meta = if (match != null) meta.substring(match.range.first) else ""
            }
            summary = fullText.substring(idx + title.length).trim().take(400)
        }

        result.add(NewsItem(meta = meta, title = title, summary = summary))
        if (result.size >= 35) break
    }

    result
}
