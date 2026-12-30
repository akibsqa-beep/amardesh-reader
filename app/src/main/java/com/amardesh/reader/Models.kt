package com.amardesh.reader

data class NewsCategory(
    val label: String,
    val url: String
)

data class NewsItem(
    val title: String,
    val url: String,
    val excerpt: String? = null,
    val section: String? = null
)

data class ArticleData(
    val url: String,
    val title: String,
    val section: String?,
    val bodyHtml: String
)

data class ReaderTab(
    val id: String,
    val url: String,
    var title: String,
    var articleData: ArticleData? = null
)

data class Bookmark(
    val id: String,
    val name: String,
    val url: String
)
