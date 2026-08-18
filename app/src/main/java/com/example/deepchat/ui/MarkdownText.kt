package com.example.deepchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 简化版 Markdown 渲染器（零依赖，专为 AI 回复的常见格式定制）：
 * 支持 ```代码块```、`行内代码`、**粗体**、# 标题、- 列表、1. 列表。
 * 思路两步：parseBlocks 把文本切成块（代码块/标题/列表/段落），
 * inline 把段落里的粗体和行内代码变成 AnnotatedString 样式。
 * 流式输出时每个字都重新解析——文本量小，性能无压力。
 */

private sealed class Block {
    data class Code(val content: String) : Block()
    data class Heading(val level: Int, val text: String) : Block()
    data class Bullet(val items: List<String>) : Block()
    data class Paragraph(val text: String) : Block()
}

private val fenceRegex = Regex("```\\w*\\n?([\\s\\S]*?)(?:```|$)")   // 流式中未闭合的```也能渲染
private val boldRegex = Regex("\\*\\*(.+?)\\*\\*")
private val codeRegex = Regex("`([^`\\n]+)`")

private fun parseBlocks(text: String): List<Block> {
    val blocks = mutableListOf<Block>()
    var rest = text.trim()
    while (rest.isNotEmpty()) {
        val fence = fenceRegex.find(rest)
        if (fence != null && fence.range.first == 0) {
            blocks += Block.Code(fence.groupValues[1])
            rest = rest.substring(fence.range.last + 1).trim()
            continue
        }
        val (head, tail) = rest.split("\n", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        when {
            head.isBlank() -> {}
            head.startsWith("### ") -> blocks += Block.Heading(3, head.drop(4))
            head.startsWith("## ") -> blocks += Block.Heading(2, head.drop(3))
            head.startsWith("# ") -> blocks += Block.Heading(1, head.drop(2))
            head.startsWith("- ") || head.startsWith("* ") -> {
                // 连续的列表行归并成一组
                val items = mutableListOf(head.drop(2))
                var remaining = tail
                while (true) {
                    val (l, r) = remaining.split("\n", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                    if (l.startsWith("- ") || l.startsWith("* ")) {
                        items += l.drop(2)
                        remaining = r
                    } else break
                }
                blocks += Block.Bullet(items)
                rest = remaining
                continue
            }
            else -> blocks += Block.Paragraph(head)
        }
        rest = tail.trim()
    }
    return blocks
}

/** 段落内样式：**粗体** 和 `行内代码` */
private fun inline(source: String, codeColor: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < source.length) {
        val bold = boldRegex.find(source, i)
        val code = codeRegex.find(source, i)
        val next = listOfNotNull(
            bold?.let { it.range.first to it },
            code?.let { it.range.first to it },
        ).minByOrNull { it.first }
        if (next == null) { append(source.substring(i)); break }
        append(source.substring(i, next.first))
        if (next.second == code) {
            pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, background = codeColor))
            append(code!!.groupValues[1])
            pop()
            i = code.range.last + 1
        } else {
            pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
            append(bold!!.groupValues[1])
            pop()
            i = bold.range.last + 1
        }
    }
}

@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val codeBg = if (isSystemInDarkTheme()) Color(0xFF1E1E1E) else Color(0xFFEFF1F3)
    val blocks = remember(text) { parseBlocks(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { b ->
            when (b) {
                is Block.Code -> Surface(
                    color = codeBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        b.content.trimEnd(),
                        modifier = Modifier
                            .padding(10.dp)
                            .horizontalScroll(rememberScrollState()),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        color = color,
                    )
                }
                is Block.Heading -> Text(
                    inline(b.text, codeBg),
                    color = color,
                    fontWeight = FontWeight.Bold,
                    fontSize = when (b.level) {
                        1 -> 20.sp; 2 -> 18.sp; else -> 16.sp
                    },
                )
                is Block.Bullet -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    b.items.forEach { item ->
                        Row {
                            Text("•  ", color = color)
                            Text(inline(item, codeBg), color = color)
                        }
                    }
                }
                is Block.Paragraph -> Text(inline(b.text, codeBg), color = color)
            }
        }
    }
}
