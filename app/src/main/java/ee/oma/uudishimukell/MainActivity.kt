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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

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
                val items = fetchNewsFromApi(page = 1)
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
                val newItems = fetchNewsFromApi(page = nextPage)
                if (newItems.isNotEmpty()) {
                    news = news + newItems
                    currentPage = nextPage
                }
            } catch (e: Exception) {
                // Vea korral olemasolevaid uudiseid ei kustutata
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
                // Ülemine nupp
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

                // Järgmise lehe laadimise nupp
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

suspend fun fetchNewsFromApi(page: Int): List<NewsItem> = withContext(Dispatchers.IO) {
    val apiUrl = "https://www.stuudio.ee/uudishimu/api/web/news?mode=normal&page=$page&rows=20&time=120"
    val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("User-Agent", "Mozilla/5.0")
        setRequestProperty("Accept", "application/json")
    }

    val jsonString = conn.inputStream.bufferedReader().use { it.readText() }
    val root = JSONObject(jsonString)
    val itemsArray = root.optJSONArray("items") ?: return@withContext emptyList()

    val result = ArrayList<NewsItem>()
    for (i in 0 until itemsArray.length()) {
        val obj = itemsArray.optJSONObject(i) ?: continue
        val title = obj.optString("title", "").trim()
        if (title.isBlank()) continue

        val source = obj.optString("source", "").trim()
        val time = obj.optString("time", obj.optString("date", "")).trim()
        val meta = if (time.isNotBlank()) "$time  $source".trim() else source
        val body = obj.optString("body", "").trim()

        result.add(NewsItem(meta = meta, title = title, summary = body))
    }

    result
}
