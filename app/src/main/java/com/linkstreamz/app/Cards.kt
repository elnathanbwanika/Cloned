package com.linkstreamz.app

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Sports
import androidx.compose.material.icons.filled.SportsBaseball
import androidx.compose.material.icons.filled.SportsBasketball
import androidx.compose.material.icons.filled.SportsCricket
import androidx.compose.material.icons.filled.SportsFootball
import androidx.compose.material.icons.filled.SportsGolf
import androidx.compose.material.icons.filled.SportsHockey
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.filled.SportsVolleyball
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent

// ─────────────────────────────────────────────────────────────────────────────
// Compact match cards.
//
// Every card is three stacked lines:
//   1. SPORT | LEAGUE                       (small, uppercase)
//   2. [crest] HOME   centre status   AWAY [crest]
//   3. footer: date + countdown for upcoming cards only (live/FT are in the middle)
//
// Only layout, spacing and typography are restyled here. All colours come from
// LinkColors / LsColor and all fonts from MonoFont / DisplayFont / BodyFont —
// no new palette values are introduced.
// ─────────────────────────────────────────────────────────────────────────────

private val MatchCardRadius = 14.dp
// Vertical padding/gaps are tightened so the third (date + countdown) line
// fits without changing the card's overall height.
private val MatchCardPadding = 12.dp
private val MatchCardVerticalPadding = 5.dp
private val MatchCardGap = 3.dp
private val MatchLeagueSize = 11.5.sp

@Composable
fun EventCard(
    event: Event,
    nowMs: Long? = null,
    onClick: () -> Unit,
) {
    // Self-ticking only while this card is composed (on screen). The delay is
    // adaptive: minute boundaries normally, 1s checks only close to a change.
    val lifecycle = LocalLifecycleOwner.current
    val visible by lifecycle.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val isVisible = visible == Lifecycle.State.STARTED || visible == Lifecycle.State.RESUMED
    val tick by produceState(
        initialValue = nowMs ?: ServerClock.now(),
        event.id,
        event.kickoffMs,
        event.addedFirst,
        event.addedSecond,
        isVisible,
    ) {
        if (nowMs != null || !isVisible) return@produceState
        while (true) {
            val current = ServerClock.now()
            value = current
            delay(MatchClock.nextTickMs(MatchClock.kickoffOf(event), event.addedFirst, event.addedSecond, current))
        }
    }
    val effectiveNow = nowMs ?: tick
    val status = MatchClock.status(event, effectiveNow)

    CardFrame(onClick = onClick) {
        CardLeague(
            icon = { SportIcon(event.sport) },
            label = listOf(event.sport, event.league).filter { it.isNotBlank() }.joinToString(" | "),
        )
        TeamRow(
            home = event.home,
            away = event.away,
            status = { MatchCenter(event, status, effectiveNow) },
        )
        // Always render the footer slot so live/finished cards keep the exact
        // same height as upcoming ones; only upcoming has text in it.
        CardFooter {
            if (status == "upcoming") {
                val date = displayWhen(event.startMs)
                val countdown = countdownText(event.startMs, effectiveNow)
                CardFooterText(
                    listOf(date, countdown?.let { "Starts in $it" })
                        .filter { !it.isNullOrBlank() }
                        .joinToString(" · "),
                )
            }
        }
    }
}

@Composable
fun HighlightCard(
    highlight: Highlight,
    onClick: () -> Unit,
    download: DownloadItem? = null,
    onDownload: (() -> Unit)? = null,
) {
    val footerNow = rememberServerNow()
    val footer = remember(highlight.playedAt, highlight.season, footerNow) {
        HighlightFooterFormatter.format(highlight.playedAt, highlight.season, footerNow)
    }
    CardFrame(onClick = onClick) {
        CardLeague(
            icon = { SportIcon(highlight.sport) },
            label = highlight.title,
            // Kept in the header: the footer is a fixed 16dp line and cannot
            // host a touch target without changing every card's height.
            trailing = { HighlightDownloadAction(download = download, onDownload = onDownload) },
        )
        TeamRow(
            home = highlight.home,
            away = highlight.away,
            status = {
                Icon(
                    sportIconFor(highlight.sport),
                    null,
                    tint = LinkColors.OrangePrimary,
                    modifier = Modifier.size(20.dp),
                )
            },
        )
        // Same footer component and style as Upcoming cards. Rendered only when
        // there is something to show, so a highlight without metadata has no
        // empty gap and keeps its natural height.
        footer.line?.let { line ->
            CardFooter {
                CardFooterText(line, contentDescription = footer.contentDescription)
            }
        }
    }
}

/**
 * Download control for a highlight card.
 *
 * Shows a download affordance, in-flight progress, or a "SAVED" marker. The
 * icon is only drawn when [onDownload] is provided, so a highlight without a
 * direct-file source simply has no control.
 */
@Composable
private fun HighlightDownloadAction(
    download: DownloadItem?,
    onDownload: (() -> Unit)?,
) {
    val progress = download?.progress ?: 0f
    when {
        download?.status == DownloadStatus.COMPLETED -> Text(
            "SAVED",
            color = LinkColors.OrangePrimary,
            fontFamily = MonoFont,
            fontSize = 9.sp,
            letterSpacing = .6.sp,
        )
        download?.isActive == true -> CircularProgressIndicator(
            progress = { progress },
            modifier = Modifier.size(16.dp),
            color = LinkColors.OrangePrimary,
            trackColor = LinkColors.OrangePrimary.copy(alpha = 0.18f),
            strokeWidth = 2.dp,
        )
        onDownload != null -> Icon(
            Icons.Default.Download,
            contentDescription = "Download highlight",
            tint = LinkColors.OrangePrimary,
            modifier = Modifier
                .size(20.dp)
                .clickable(onClick = onDownload),
        )
    }
}

@Composable
fun SingleItemCard(
    categoryLine: String,
    team: Team,
    statusText: String?,
    isLive: Boolean,
    onClick: () -> Unit,
    imageLoader: coil.ImageLoader? = null,
) {
    CardFrame(onClick = onClick) {
        CardLeague(
            icon = { SportIcon(categoryLine) },
            label = categoryLine,
        )
        TeamRowSingle(
            team = team,
            status = statusText?.let {
                {
                    Text(
                        it,
                        color = if (isLive) Color(0xFFFF3B30) else LinkColors.MutedText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            imageLoader = imageLoader,
        )
        // Always render the footer slot (empty) so this card matches the
        // height of events/highlights; the status is already in the middle.
        CardFooter { }
    }
}

@Composable
private fun CardFrame(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val borderAlpha by animateFloatAsState(
        targetValue = if (isPressed) 0.12f else 0.08f,
        label = "borderAlpha",
    )
    val scale by animateFloatAsState(targetValue = if (isPressed) 0.99f else 1f, label = "scale")

    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(MatchCardRadius))
            .background(LinkColors.CardBg)
            .border(1.dp, LinkColors.OrangePrimary.copy(alpha = borderAlpha), RoundedCornerShape(MatchCardRadius))
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick)
        .padding(horizontal = MatchCardPadding, vertical = MatchCardVerticalPadding),
    verticalArrangement = Arrangement.spacedBy(MatchCardGap),
    ) {
        content()
    }
}

@Composable
private fun CardLeague(
    icon: @Composable () -> Unit,
    label: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        icon()
        Text(
            text = label.ifBlank { "Sports" }.uppercase(),
            color = Color(0xFFE3D3C4),
            fontSize = MatchLeagueSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = .4.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/**
 * The one footer text style shared by Upcoming and Highlight cards, so their
 * typography can never drift apart.
 */
@Composable
internal fun CardFooterText(text: String, contentDescription: String? = null) {
    Text(
        text = text,
        color = LinkColors.OrangePrimary,
        fontFamily = MonoFont,
        fontSize = 10.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = contentDescription?.let { description ->
            Modifier.semantics { this.contentDescription = description }
        } ?: Modifier,
    )
}

/** Centred footer line; its content is supplied by each card type. */
@Composable
private fun CardFooter(content: @Composable () -> Unit) {
    // A Box around a single Text reports zero height to Column's spacedBy, so
    // the footer used to paint on top of the team row. A Row with a real height
    // keeps the three card lines apart.
    Row(
        Modifier
            .fillMaxWidth()
            .height(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

@Composable
fun Crest(
    team: Team,
    size: androidx.compose.ui.unit.Dp = TeamBadgeSize,
    imageLoader: coil.ImageLoader? = null,
) {
    val fallbackText = team.initials.take(3).uppercase().takeIf { it.isNotBlank() } ?: "?"

    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (!team.logo.isNullOrBlank()) {
            val modelData = remember(team.logo) {
                if (team.logo.startsWith("data:image")) {
                    try {
                        val base64String = team.logo.substringAfter(",")
                        android.util.Base64.decode(base64String, android.util.Base64.DEFAULT)
                    } catch (e: Exception) {
                        team.logo
                    }
                } else {
                    team.logo
                }
            }

            SubcomposeAsyncImage(
                model = coil.request.ImageRequest.Builder(LocalContext.current)
                    .data(modelData)
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                imageLoader = imageLoader ?: coil.Coil.imageLoader(LocalContext.current),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            ) {
                when (painter.state) {
                    is coil.compose.AsyncImagePainter.State.Success -> SubcomposeAsyncImageContent()
                    else -> BadgeFallback(fallbackText, size)
                }
            }
        } else {
            BadgeFallback(fallbackText, size)
        }
    }
}

@Composable
private fun BadgeFallback(text: String, size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            color = LinkColors.MutedText,
            fontSize = if (size < 32.dp) 9.sp else 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MatchCenter(event: Event, status: String, nowMs: Long) {
    when (status) {
        "live" -> {
            val label = MatchClock.eventLabel(event, nowMs) ?: "LIVE"
            val halfTime = label == "HT" || label.equals("Half time", ignoreCase = true)
            if (halfTime) {
                Text(
                    text = "HT",
                    color = LinkColors.OrangePrimary.copy(alpha = 0.7f),
                    fontFamily = MonoFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            } else {
                LiveIndicatorRadar(text = label)
            }
        }
        "upcoming" -> Text(
            // The date + "Starts in" live in the footer; keep the middle short.
            "vs",
            color = LinkColors.MutedText,
            fontFamily = MonoFont,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        else -> Text("FT", color = LinkColors.MutedText, fontFamily = MonoFont, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
fun LiveIndicatorRadar(text: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val infiniteTransition = rememberInfiniteTransition(label = "radar")

        val scale by infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 2.5f,
            animationSpec = infiniteRepeatable(animation = tween(1500), repeatMode = RepeatMode.Restart),
            label = "radar_scale",
        )
        val alpha by infiniteTransition.animateFloat(
            initialValue = 0.8f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(animation = tween(1500), repeatMode = RepeatMode.Restart),
            label = "radar_alpha",
        )

        Box(Modifier.size(8.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                    }
                    .background(LinkColors.OrangePrimary, CircleShape),
            )
            Box(
                Modifier.matchParentSize().background(LinkColors.OrangePrimary, CircleShape),
            )
        }

        Text(
            text = text.uppercase(),
            color = LinkColors.OrangePrimary,
            fontFamily = MonoFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun SportIcon(sport: String) {
    // Static, sport-specific leading icon. No blinking here — the live state
    // is already signalled by the pulsing dot in the middle of the card.
    val icon = sportIconFor(sport)

    Icon(icon, null, tint = LinkColors.OrangePrimary, modifier = Modifier.size(14.dp))
}

/** Maps the feed's sport string to a Material sport icon. Never throws. */
private fun sportIconFor(sport: String) = when (sport.trim().lowercase()) {
    "football", "soccer", "futbol" -> Icons.Default.SportsSoccer
    "american football", "nfl", "rugby" -> Icons.Default.SportsFootball
    "basketball", "nba" -> Icons.Default.SportsBasketball
    "baseball", "mlb" -> Icons.Default.SportsBaseball
    "cricket" -> Icons.Default.SportsCricket
    "tennis" -> Icons.Default.SportsTennis
    "golf" -> Icons.Default.SportsGolf
    "hockey", "ice hockey" -> Icons.Default.SportsHockey
    "volleyball" -> Icons.Default.SportsVolleyball
    "boxing", "mma", "ufc", "wrestling" -> Icons.Default.SportsMma
    else -> Icons.Default.Sports
}

@Composable
fun MiniCard(
    title: String,
    subtitle: String,
    home: Team?,
    away: Team?,
    current: Boolean,
    trailing: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val borderAlpha by animateFloatAsState(targetValue = if (isPressed) 0.12f else 0.08f, label = "border")
    val scale by animateFloatAsState(targetValue = if (isPressed) 0.99f else 1f, label = "scale")

    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(MatchCardRadius))
            .background(if (current) LinkColors.OrangePrimary.copy(alpha = 0.14f) else LinkColors.CardBg)
            .border(1.dp, LinkColors.OrangePrimary.copy(alpha = borderAlpha), RoundedCornerShape(MatchCardRadius))
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick)
            .padding(10.dp, 10.dp, 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TeamRow(
            home = home,
            away = away,
            status = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        title,
                        color = LinkColors.PrimaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        subtitle,
                        color = LinkColors.MutedText,
                        fontFamily = MonoFont,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    trailing()
                }
            },
        )
    }
}
