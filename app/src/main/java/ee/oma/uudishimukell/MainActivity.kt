package ee.oma.uudishimukell

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

data class NewsItem(
    val meta: String,
    val title: String,
    val summary: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                UudishimuScreen()
            }
        }
    }
}

@Composable
fun UudishimuScreen() {
    var news by remember { mutableStateOf<List<NewsItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var expandedIndex by remember { mutableStateOf<Int?>(null) }

    val scope = rememberCoroutineScope()
    val listState = rememberScalingLazyListState()

    fun refresh() {
        scope.launch {
            isLoading = true
            errorMsg = null
            expandedIndex = null
            try {
                news = fetchUudishimuNews()
                if (news.isEmpty()) {
                    errorMsg = "Uudiseid ei leitud."
                }
            } catch (e: Exception) {
                errorMsg = "Viga: ${e.localizedMessage ?: "ühendus ebaõnnestus"}"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refresh()
    }

    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        if (isLoading && news.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            ScalingLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 28.dp,
                    bottom = 36.dp,
                    start = 10.dp,
                    end = 10.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    Chip(
                        onClick = { refresh() },
                        label = {
                            Text(if (isLoading) "Laen..." else "Värskenda (v2)")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (errorMsg != null) {
                    item {
                        Text(
                            text = errorMsg ?: "",
                            color = Color(0xFFFF8A80),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                itemsIndexed(news) { index, item ->
                    val isExpanded = expandedIndex == index
                    Card(
                        onClick = {
                            expandedIndex = if (isExpanded) null else index
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (item.meta.isNotBlank()) {
                                Text(
                                    text = item.meta,
                                    fontSize = 11.sp,
                                    color = Color(0xFF90CAF9)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                            }
                            Text(
                                text = item.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = if (isExpanded) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isExpanded && item.summary.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = item.summary,
                                    fontSize = 12.sp,
                                    color = Color(0xFFCCCCCC)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

suspend fun fetchUudishimuNews(): List<NewsItem> = withContext(Dispatchers.IO) {
    val doc = Jsoup.connect("https://www.stuudio.ee/uudishimu/")
        .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
        .followRedirects(true)
        .timeout(15_000)
        .get()

    val result = ArrayList<NewsItem>()
    val seenTitles = HashSet<String>()
    val timeRegex = Regex("""\b([ETKNRLP]?\d{1,2}:\d{2})\b""")

    // Viis 1: linkide kaudu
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
                meta = if (match != null) match.value else ""
            }
            summary = fullText.substring(idx + title.length).trim().take(400)
        }

        result.add(NewsItem(meta = meta, title = title, summary = summary))
        if (result.size >= 35) break
    }

    // Viis 2 (tagavara): loe otse tekstist kui lingid ei haakunud
    if (result.isEmpty()) {
        val bodyText = doc.body().text()
        val regex = Regex("""([ETKNRLP]?\d{1,2}:\d{2}\s+[^H\n]{2,25}?\s+H)\s+([^\n]{15,220}?)""")
        for (m in regex.findAll(bodyText)) {
            val meta = m.groupValues[1].removeSuffix("H").trim()
            val t = m.groupValues[2].trim()
            if (seenTitles.add(t)) {
                result.add(NewsItem(meta = meta, title = t, summary = ""))
            }
            if (result.size >= 35) break
        }
    }

    result
}
