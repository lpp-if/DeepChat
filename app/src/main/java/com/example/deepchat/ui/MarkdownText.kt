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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 精制版 Markdown 渲染器：
 * - 代码块：深色独立背景 + 左侧色条 + 水平滚动
 * - 行内代码：胶囊背景 + 等宽字体
 * - 粗体/标题：字重层次分明
 * - 列表：统一缩进和圆点
 */

private sealed class Block {
    data class Code(val content: String) : Block()
    data class Heading(val level: Int, val text: String) : Block()
    data class Bullet(val items: List<String>) : Block()
    data class NumberedList(val items: List<String>) : Block()
    data class Paragraph(val text: String) : Block()
}

private val fenceRegex = Regex("```(\\w*)\\n?([\\s\\S]*?)(?:```|$)")
private val boldRegex = Regex("\\*\\*(.+?)\\*\\*")
private val italicRegex = Regex("\\*(?!\\s)(.+?)\\*")
private val codeRegex = Regex("`([^`\\n]+)`")

private fun parseBlocks(text: String): List<Block> {
    val blocks = mutableListOf<Block>()
    var rest = text.trim()
    while (rest.isNotEmpty()) {
        val fence = fenceRegex.find(rest)
        if (fence != null && fence.range.first == 0) {
            blocks += Block.Code(fence.groupValues[2])
            rest = rest.substring(fence.range.last + 1).trim()
            continue
        }
        val lines = rest.split("\n", limit = 2)
        val head = lines[0]
        val tail = if (lines.size > 1) lines[1] else ""
        when {
            head.isBlank() -> {}
            head.startsWith("### ") -> blocks += Block.Heading(3, head.drop(4))
            head.startsWith("## ") -> blocks += Block.Heading(2, head.drop(3))
            head.startsWith("# ") -> blocks += Block.Heading(1, head.drop(2))
            head.matches(Regex("^\\d+\\.\\s.+")) -> {
                val items = mutableListOf<String>()
                var remaining = rest
                while (true) {
                    val ls = remaining.split("\n", limit = 2)
                    val l = ls[0]
                    val r = if (ls.size > 1) ls[1] else ""
                    if (l.matches(Regex("^\\d+\\.\\s.+"))) {
                        items += l.replaceFirst(Regex("^\\d+\\.\\s"), "")
                        remaining = r
                    } else break
                }
                blocks += Block.NumberedList(items)
                rest = remaining
                continue
            }
            head.startsWith("- ") || head.startsWith("* ") -> {
                val items = mutableListOf(head.drop(2))
                var remaining = tail
                while (true) {
                    val ls = remaining.split("\n", limit = 2)
                    val l = ls[0]
                    val r = if (ls.size > 1) ls[1] else ""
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

private fun inline(source: String, codeBg: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < source.length) {
        val bold = boldRegex.find(source, i)
        val italic = italicRegex.find(source, i)
        val code = codeRegex.find(source, i)
        val next = listOfNotNull(
            bold?.let { it.range.first to it },
            italic?.let { it.range.first to it },
            code?.let { it.range.first to it },
        ).minByOrNull { it.first }
        if (next == null) { append(source.substring(i)); break }
        append(source.substring(i, next.first))
        when (next.second) {
            code -> {
                pushStyle(SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    background = codeBg,
                    fontWeight = FontWeight.Medium,
                ))
                append(code!!.groupValues[1])
                pop()
                i = code.range.last + 1
            }
            bold -> {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(bold!!.groupValues[1])
                pop()
                i = bold.range.last + 1
            }
            italic -> {
                pushStyle(SpanStyle(fontWeight = FontWeight.Medium))
                append(italic!!.groupValues[1])
                pop()
                i = italic.range.last + 1
            }
        }
    }
}

@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val isDark = isSystemInDarkTheme()
    val codeBg = if (isDark) InlineCodeBgDark else InlineCodeBgLight
    val codeBlockBg = if (isDark) CodeBlockBgDark else CodeBlockBgLight
    val blocks = remember(text) { parseBlocks(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { b ->
            when (b) {
                is Block.Code -> Surface(
                    color = codeBlockBg,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                    tonalElevation = 0.dp,
                ) {
                    Text(
                        b.content.trimEnd(),
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .horizontalScroll(rememberScrollState()),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = if (isDark) Color(0xFFD0D4E0) else Color(0xFF2D2D3A),
                    )
                }
                is Block.Heading -> Text(
                    inline(b.text, codeBg),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = when (b.level) {
                        1 -> 20.sp; 2 -> 17.sp; else -> 15.sp
                    },
                    lineHeight = when (b.level) {
                        1 -> 28.sp; 2 -> 25.sp; else -> 22.sp
                    },
                )
                is Block.Bullet -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    b.items.forEach { item ->
                        Row(modifier = Modifier.padding(start = 2.dp)) {
                            Text(
                                "•  ",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(inline(item, codeBg), color = color, lineHeight = 22.sp)
                        }
                    }
                }
                is Block.NumberedList -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    b.items.forEachIndexed { idx, item ->
                        Row(modifier = Modifier.padding(start = 2.dp)) {
                            Text(
                                "${idx + 1}. ",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(inline(item, codeBg), color = color, lineHeight = 22.sp)
                        }
                    }
                }
                is Block.Paragraph -> Text(
                    inline(b.text, codeBg),
                    color = color,
                    lineHeight = 22.sp,
                )
            }
        }
    }
}
