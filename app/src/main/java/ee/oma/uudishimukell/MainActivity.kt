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
    var currentPage by remember { mutableStateOf(1) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var expandedIndex by remember { mutableStateOf<Int?>(null) }

    val scope = rememberCoroutineScope()
    val listState = rememberScalingLazyListState()

    fun refresh() {
        scope.launch {
            isLoading = true
            errorMsg = null
            expandedIndex = null
            currentPage = 1
            try {
                val items = fetchUudishimuNews(page = 1)
                news = items
                if (items.isEmpty()) {
                    errorMsg = "Uudiseid ei leitud."
                }
            } catch (e: Exception) {
                errorMsg = "Viga: ${e.localizedMessage ?: "ühendus ebaõnnestus"}"
            } finally {
                isLoading = false
            }
        }
    }

    fun loadNextPage() {
        if (isLoadingMore) return
        scope.launch {
            isLoadingMore = true
            val nextPage = currentPage + 1
            try {
                val newItems = fetchUudishimuNews(page = nextPage)
                if (newItems.isNotEmpty()) {
                    news = news + newItems
                    currentPage = nextPage
                }
            } catch (e: Exception) {
                // Vea korral jäävad olemasolevad uudised alles
            } finally {
                isLoadingMore = false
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
                contentPadding = PaddingValues(top = 28.dp, bottom = 36.dp, start = 10.dp, end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Ülemine värskendamise nupp
                item {
                    Chip(
                        onClick = { refresh() },
                        label = {
                            Text(if (isLoading) "Laen..." else "Värskenda")
                        },
                        secondaryLabel = {
                            Text("Leht $currentPage", fontSize = 10.sp)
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

                // Uudiste nimekiri
                itemsIndexed(news) { index, item ->
                    val isExpanded = expandedIndex == index
                    Card(
                        onClick = { expandedIndex = if (isExpanded) null else index },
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

                // Nupu näitamine järgmise lehe laadimiseks
                if (news.isNotEmpty()) {
                    item {
                        Chip(
                            onClick = { loadNextPage() },
                            label = {
                                Text(
                                    if (isLoadingMore) "Laen lehte ${currentPage + 1}..."
                                    else "Laadi järgmine leht (${currentPage + 1})"
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

suspend fun fetchUudishimuNews(page: Int): List<NewsItem> = withContext(Dispatchers.IO) {
    val url = if (page == 1) {
        "https://www.stuudio.ee/uudishimu/"
    } else {
        "https://www.stuudio.ee/uudishimu/?page=$page"
    }

    val doc = Jsoup.connect(url)
        .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
        .header("Accept-Language", "et,et-EE;q=0.9,en;q=0.8")
        .followRedirects(true)
        .timeout(15_000)
        .get()

    val result = ArrayList<NewsItem>()
    val seenTitles = HashSet<String>()
    val timeRegex = Regex("""\b([ETKNRLP]?\d{1,2}:\d{2})\b""")

    for (titleEl in doc.select("a.kast-title")) {
        val title = titleEl.text().trim()
        if (title.length < 5 || !seenTitles.add(title)) continue

        var card = titleEl.parent()
        var steps = 0
        while (card != null && steps < 3) {
            val cls = card.className()
            if (cls.contains("kast") && !cls.contains("kast-title")) break
            card = card.parent()
            steps++
        }

        val cardText = card?.text()?.trim().orEmpty()

        // Kellaaeg ja allikas
        var meta = ""
        val timeMatch = timeRegex.find(cardText)
        if (timeMatch != null) {
            val after = cardText.substring(timeMatch.range.first).take(35)
            meta = after.split("\n")[0].replace("H", "").trim()
        }

        // Lühikirjeldus (kui on olemas)
        var summary = card?.select(".kast-desc, .kast-text, .kast-body, p")?.text()?.trim().orEmpty()
        if (summary.isBlank() && cardText.contains(title)) {
            val idx = cardText.indexOf(title)
            val rest = cardText.substring(idx + title.length).trim()
            if (rest.length > 10) {
                summary = rest.take(300)
            }
        }

        result.add(NewsItem(meta = meta, title = title, summary = summary))
        if (result.size >= 40) break
    }

    result
}
