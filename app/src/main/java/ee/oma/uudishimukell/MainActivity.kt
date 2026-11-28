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
                    errorMsg = "Uudiseid ei leitud (lehe struktuur võis muutuda)."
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
                            Text(if (isLoading) "Laen..." else "Värskenda uudiseid")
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
        .userAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
        .timeout(12_000)
        .get()

    val timeRegex = Regex("""\b([ETKNRLP]?\d{1,2}:\d{2})\b""")
    val seenUrls = HashSet<String>()
    val result = ArrayList<NewsItem>()

    for (link in doc.select("a[href]")) {
        val href = link.absUrl("href")
        val title = link.text().trim()

        if (!href.startsWith("http")) continue
        if (href.contains("stuudio.ee", ignoreCase = true)) continue
        if (title.length < 15) continue
        if (!seenUrls.add(href)) continue

        var block = link.parent()
        var steps = 0
        while (block != null && steps < 3) {
            val txt = block.text()
            if (timeRegex.containsMatchIn(txt) && txt.length < 1800) break
            val nextParent = block.parent()
            if (nextParent == null || nextParent.text().length > 2200) break
            block = nextParent
            steps++
        }

        val fullText = block?.text()?.trim().orEmpty()
        val idx = fullText.indexOf(title)

        var meta = ""
        var summary = ""
        if (idx >= 0) {
            meta = fullText.substring(0, idx)
                .trim()
                .removeSuffix("H")
                .trim()
            if (meta.length > 40) {
                val match = timeRegex.find(meta)
                meta = if (match != null) meta.substring(match.range.first) else ""
            }
            summary = fullText.substring(idx + title.length)
                .trim()
                .take(400)
        }

        result.add(NewsItem(meta = meta, title = title, summary = summary))
        if (result.size >= 30) break
    }

    result
}
