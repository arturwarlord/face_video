package com.facevideo.app

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextOverflow

/**
 * One tappable range in a chat message. Ranges refer to the original visible
 * message text so punctuation and surrounding words remain unchanged.
 */
internal data class ChatMessageLink(
    val start: Int,
    val endExclusive: Int,
    val visibleText: String,
    val uri: String
)

private val WEB_LINK_PATTERN = Regex(
    """(?i)(?<![\p{L}\p{N}_@])(?:(?:https?://)?(?:www\.)?(?:[\p{L}\p{N}-]+\.)+[\p{L}]{2,63})(?::\d{1,5})?(?:/[^\s<>"']*)?(?:\?[^\s<>"']*)?(?:#[^\s<>"']*)?"""
)

private val EMAIL_LINK_PATTERN = Regex(
    """(?i)(?<![\p{L}\p{N}_.+%-])[\p{L}\p{N}._%+-]+@(?:[\p{L}\p{N}-]+\.)+[\p{L}]{2,63}(?![\p{L}\p{N}_-])"""
)

private val MAILTO_LINK_PATTERN = Regex(
    """(?i)(?<![\p{L}\p{N}_])mailto:[^\s<>"']+"""
)

private val TRAILING_LINK_PUNCTUATION = setOf('.', ',', '!', '?', ';', ':', ')', ']', '}')

/**
 * Finds web links (including bare domains and www addresses), mailto links and
 * email addresses. Final sentence punctuation is excluded from the clickable
 * range, so "https://example.com." opens without the final dot.
 */
internal fun findChatMessageLinks(text: String): List<ChatMessageLink> {
    if (text.isBlank()) return emptyList()

    val matches = buildList {
        WEB_LINK_PATTERN.findAll(text).forEach { match ->
            addLinkMatch(text, match.range.first, match.range.last + 1) { visible ->
                if (
                    visible.startsWith("http://", ignoreCase = true) ||
                    visible.startsWith("https://", ignoreCase = true)
                ) visible else "https://$visible"
            }
        }

        MAILTO_LINK_PATTERN.findAll(text).forEach { match ->
            addLinkMatch(text, match.range.first, match.range.last + 1) { visible -> visible }
        }

        EMAIL_LINK_PATTERN.findAll(text).forEach { match ->
            addLinkMatch(text, match.range.first, match.range.last + 1) { visible ->
                "mailto:$visible"
            }
        }
    }

    return matches
        .sortedWith(compareBy<ChatMessageLink> { it.start }.thenByDescending { it.endExclusive })
        .fold(mutableListOf<ChatMessageLink>()) { accepted, candidate ->
            if (accepted.none {
                    candidate.start < it.endExclusive && candidate.endExclusive > it.start
                }
            ) {
                accepted += candidate
            }
            accepted
        }
}

private inline fun MutableList<ChatMessageLink>.addLinkMatch(
    source: String,
    start: Int,
    matchEndExclusive: Int,
    uriForVisibleText: (String) -> String
) {
    var end = matchEndExclusive
    while (end > start && source[end - 1] in TRAILING_LINK_PUNCTUATION) end--
    if (end <= start) return

    val visible = source.substring(start, end)
    add(
        ChatMessageLink(
            start = start,
            endExclusive = end,
            visibleText = visible,
            uri = uriForVisibleText(visible)
        )
    )
}

/** Builds Compose text with native URL annotations handled by Android's UriHandler. */
internal fun buildChatMessageAnnotatedString(
    text: String,
    linkColor: Color
): AnnotatedString {
    val links = findChatMessageLinks(text)
    if (links.isEmpty()) return AnnotatedString(text)

    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline
        )
    )

    return buildAnnotatedString {
        var cursor = 0
        links.forEach { link ->
            if (link.start > cursor) append(text.substring(cursor, link.start))
            withLink(LinkAnnotation.Url(link.uri, linkStyles)) {
                append(link.visibleText)
            }
            cursor = link.endExclusive
        }
        if (cursor < text.length) append(text.substring(cursor))
    }
}

/** Text renderer shared by normal message bodies, captions and reply previews. */
@Composable
internal fun LinkifiedChatMessageText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    linkColor: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip
) {
    val annotatedText = remember(text, linkColor) {
        buildChatMessageAnnotatedString(text, linkColor)
    }
    Text(
        text = annotatedText,
        color = color,
        fontSize = fontSize,
        modifier = modifier,
        maxLines = maxLines,
        overflow = overflow
    )
}
