package com.holyvideo.app.leepark

import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import uniffi.park_ffi.TranslatedPassage

/** 小说正文中的 Markdown/HTML 图片标记（绝对偏移针对 Rust NovelDocument.text）。 */
data class NovelImageToken(val start: Int, val end: Int, val url: String, val alt: String)

/**
 * 小说富文本图片与译文混排纯逻辑：
 * - [findImages] 解析 `![alt](https://…)` 与 `<img src="https://…">`；
 * - [buildAnnotated] 生成带 inlineContent（`novel_img_<index>`）与译文的 AnnotatedString；
 * - [paragraphText] 生成用于精确分页与笔记偏移的纯文本（图片占位为 `[图片：alt]`）。
 */
object NovelRichText {
    private val markdownImage = Regex("""!\[([^\]]*)\]\((https?://[^\s)]+)\)""", RegexOption.IGNORE_CASE)
    private val htmlImage = Regex("""<img\b[^>]*\bsrc\s*=\s*["'](https?://[^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)

    fun findImages(text: String): List<NovelImageToken> {
        val hits = ArrayList<NovelImageToken>()
        markdownImage.findAll(text).forEach { match ->
            val url = match.groupValues.getOrNull(2).orEmpty()
            if (url.isNotBlank()) {
                hits.add(NovelImageToken(match.range.first, match.range.last + 1, url, match.groupValues.getOrNull(1).orEmpty()))
            }
        }
        htmlImage.findAll(text).forEach { match ->
            val url = match.groupValues.getOrNull(1).orEmpty()
            if (url.isNotBlank()) {
                hits.add(NovelImageToken(match.range.first, match.range.last + 1, url, "插图"))
            }
        }
        val out = ArrayList<NovelImageToken>()
        for (token in hits.sortedBy { it.start }) {
            if (out.isEmpty() || token.start >= out.last().end) out.add(token)
        }
        return out
    }

    private fun appendRich(
        builder: AnnotatedString.Builder,
        text: String,
        images: List<NovelImageToken>,
        from: Int,
        to: Int,
    ) {
        if (from >= to) return
        var cursor = from
        for ((index, image) in images.withIndex()) {
            if (image.end <= from || image.start >= to) continue
            val start = image.start.coerceAtLeast(cursor)
            val end = image.end.coerceAtMost(to)
            if (start > cursor) builder.append(text.substring(cursor, start))
            builder.appendInlineContent("novel_img_$index", image.alt.ifBlank { "图片" })
            cursor = end
        }
        if (cursor < to) builder.append(text.substring(cursor, to))
    }

    private fun appendPlain(
        builder: StringBuilder,
        text: String,
        images: List<NovelImageToken>,
        from: Int,
        to: Int,
    ) {
        if (from >= to) return
        var cursor = from
        for (image in images) {
            if (image.end <= from || image.start >= to) continue
            val start = image.start.coerceAtLeast(cursor)
            val end = image.end.coerceAtMost(to)
            if (start > cursor) builder.append(text, cursor, start)
            builder.append(if (image.alt.isBlank()) "[图片]" else "[图片：${image.alt}]")
            cursor = end
        }
        if (cursor < to) builder.append(text, cursor, to)
    }

    fun buildAnnotated(
        text: String,
        images: List<NovelImageToken>,
        translation: List<TranslatedPassage>,
        showTranslation: Boolean,
        accent: Color,
    ): AnnotatedString = buildAnnotatedString {
        val spans = if (!showTranslation || translation.isEmpty()) emptyList() else translation
            .filter { it.start >= 0 && it.end >= it.start && it.start < text.length }
            .sortedBy { it.start }
        if (spans.isEmpty()) {
            appendRich(this, text, images, 0, text.length)
        } else {
            var cursor = 0
            for (passage in spans) {
                val start = passage.start.toInt().coerceIn(0, text.length)
                val end = passage.end.toInt().coerceIn(start, text.length)
                if (start > cursor) appendRich(this, text, images, cursor, start)
                appendRich(this, text, images, start, end)
                append("\n")
                withStyle(SpanStyle(color = accent)) {
                    append("〔译〕")
                    append(passage.translation)
                }
                append("\n")
                cursor = end
            }
            if (cursor < text.length) appendRich(this, text, images, cursor, text.length)
        }
    }

    fun paragraphText(
        text: String,
        images: List<NovelImageToken>,
        translation: List<TranslatedPassage>,
        showTranslation: Boolean,
    ): String {
        val out = StringBuilder()
        val spans = if (!showTranslation || translation.isEmpty()) emptyList() else translation
            .filter { it.start >= 0 && it.end >= it.start && it.start < text.length }
            .sortedBy { it.start }
        if (spans.isEmpty()) {
            appendPlain(out, text, images, 0, text.length)
        } else {
            var cursor = 0
            for (passage in spans) {
                val start = passage.start.toInt().coerceIn(0, text.length)
                val end = passage.end.toInt().coerceIn(start, text.length)
                if (start > cursor) appendPlain(out, text, images, cursor, start)
                appendPlain(out, text, images, start, end)
                out.append("\n〔译〕").append(passage.translation).append("\n")
                cursor = end
            }
            if (cursor < text.length) appendPlain(out, text, images, cursor, text.length)
        }
        return out.toString()
    }
}
