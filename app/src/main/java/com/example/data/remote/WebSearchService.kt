package com.example.data.remote

import android.net.Uri
import android.util.Log
import com.example.data.model.AssistantLanguage
import com.example.data.model.WebResearchBundle
import com.example.data.model.WebSearchItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "WebSearchService"

class WebSearchService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    suspend fun searchInternet(
        query: String,
        preferredLanguage: AssistantLanguage = AssistantLanguage.AUTO
    ): WebResearchBundle = withContext(Dispatchers.IO) {
        val trimmedQuery = query.trim()
        val encodedQuery = Uri.encode(trimmedQuery)
        val detectedLang = if (preferredLanguage == AssistantLanguage.AUTO) {
            AssistantLanguage.detectFromText(trimmedQuery)
        } else {
            preferredLanguage
        }

        val results = mutableListOf<WebSearchItem>()

        // 1. Query Wikipedia in the user's detected language if non-English, then English Wikipedia
        if (detectedLang != AssistantLanguage.ENGLISH) {
            results += fetchWikipediaResults(trimmedQuery, detectedLang.wikiSubdomain)
        }
        results += fetchWikipediaResults(trimmedQuery, "en")

        // 2. Query DuckDuckGo Instant Answer API for web definitions, entities, and reference URLs
        results += fetchDuckDuckGoInstantAnswers(trimmedQuery)

        // Deduplicate by URL while preserving order
        val uniqueResults = results.distinctBy { it.url }.take(8)

        WebResearchBundle(
            query = trimmedQuery,
            results = uniqueResults,
            videoSearchUrl = "https://www.youtube.com/results?search_query=$encodedQuery",
            scholarSearchUrl = "https://scholar.google.com/scholar?q=$encodedQuery",
            imageSearchUrl = "https://commons.wikimedia.org/w/index.php?search=$encodedQuery&title=Special:MediaSearch&type=image"
        )
    }

    private fun fetchWikipediaResults(query: String, langCode: String): List<WebSearchItem> {
        return try {
            val encoded = Uri.encode(query)
            val url = "https://$langCode.wikipedia.org/w/api.php?action=query&generator=search" +
                "&gsrsearch=$encoded&gsrlimit=4&prop=extracts|pageimages|info" +
                "&exintro=1&explaintext=1&exsentences=3&piprop=thumbnail&pithumbsize=320" +
                "&inprop=url&format=json&utf8=1"

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "AzKAI-AndroidAssistant/1.0 (educational research)")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return emptyList()

                val root = JSONObject(body)
                val queryObj = root.optJSONObject("query") ?: return emptyList()
                val pages = queryObj.optJSONObject("pages") ?: return emptyList()

                val items = mutableListOf<WebSearchItem>()
                val keys = pages.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val page = pages.optJSONObject(key) ?: continue
                    val title = page.optString("title").trim()
                    val extract = page.optString("extract").trim()
                    val fullUrl = page.optString("fullurl").trim()
                    val thumb = page.optJSONObject("thumbnail")?.optString("source")?.takeIf { it.isNotBlank() }

                    if (title.isNotBlank() && fullUrl.isNotBlank()) {
                        items += WebSearchItem(
                            title = title,
                            snippet = extract.ifBlank { "Wikipedia article on $title." },
                            url = fullUrl,
                            sourceName = "Wikipedia (${langCode.uppercase()})",
                            imageUrl = thumb,
                            resourceType = if (thumb != null) "Article & Image" else "Encyclopedia"
                        )
                    }
                }
                items
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Wikipedia search failed for lang=$langCode", e)
            emptyList()
        }
    }

    private fun fetchDuckDuckGoInstantAnswers(query: String): List<WebSearchItem> {
        return try {
            val encoded = Uri.encode(query)
            val url = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "AzKAI-AndroidAssistant/1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return emptyList()

                val root = JSONObject(body)
                val items = mutableListOf<WebSearchItem>()

                val abstractText = root.optString("AbstractText").trim()
                val abstractUrl = root.optString("AbstractURL").trim()
                val heading = root.optString("Heading").trim()
                val abstractSource = root.optString("AbstractSource").trim().ifBlank { "DuckDuckGo" }
                val image = root.optString("Image").trim().let {
                    if (it.startsWith("/")) "https://duckduckgo.com$it" else it
                }.takeIf { it.startsWith("http") }

                if (abstractText.isNotBlank() && abstractUrl.isNotBlank()) {
                    items += WebSearchItem(
                        title = heading.ifBlank { query },
                        snippet = abstractText,
                        url = abstractUrl,
                        sourceName = abstractSource,
                        imageUrl = image,
                        resourceType = "Reference"
                    )
                }

                val related = root.optJSONArray("RelatedTopics")
                if (related != null) {
                    for (i in 0 until minOf(related.length(), 4)) {
                        val topic = related.optJSONObject(i) ?: continue
                        val firstUrl = topic.optString("FirstURL").trim()
                        val text = topic.optString("Text").trim()
                        if (firstUrl.startsWith("http") && text.isNotBlank()) {
                            val titlePart = text.substringBefore(" - ").take(80)
                            items += WebSearchItem(
                                title = titlePart,
                                snippet = text,
                                url = firstUrl,
                                sourceName = "DuckDuckGo Web",
                                resourceType = "Web Resource"
                            )
                        }
                    }
                }
                items
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "DuckDuckGo search failed", e)
            emptyList()
        }
    }
}
