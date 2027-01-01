package com.example.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.i18n.AppLanguage
import com.example.ui.components.LanguagePickerChip
import com.example.ui.components.LanguagePickerDialog
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

private data class IntroPageContent(
    val eyebrow: String,
    val titleTop: String,
    val titleAccent: String,
    val description: String,
    val highlights: List<String>,
    val icon: ImageVector
)

@Composable
fun IntroScreen(
    currentLanguage: AppLanguage = AppLanguage.ENGLISH,
    onSelectLanguage: (AppLanguage) -> Unit = {},
    onContinueToSignUp: () -> Unit,
    onGoToSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showLanguagePicker by remember { mutableStateOf(false) }

    val pages = listOf(
        IntroPageContent(
            eyebrow = stringResource(R.string.intro_page1_eyebrow),
            titleTop = stringResource(R.string.intro_page1_title_top),
            titleAccent = stringResource(R.string.intro_page1_title_accent),
            description = stringResource(R.string.intro_page1_desc),
            highlights = listOf(
                stringResource(R.string.intro_page1_chip1),
                stringResource(R.string.intro_page1_chip2),
                stringResource(R.string.intro_page1_chip3)
            ),
            icon = Icons.Rounded.Bolt
        ),
        IntroPageContent(
            eyebrow = stringResource(R.string.intro_page2_eyebrow),
            titleTop = stringResource(R.string.intro_page2_title_top),
            titleAccent = stringResource(R.string.intro_page2_title_accent),
            description = stringResource(R.string.intro_page2_desc),
            highlights = listOf(
                stringResource(R.string.intro_page2_chip1),
                stringResource(R.string.intro_page2_chip2),
                stringResource(R.string.intro_page2_chip3)
            ),
            icon = Icons.Rounded.VerifiedUser
        ),
        IntroPageContent(
            eyebrow = stringResource(R.string.intro_page3_eyebrow),
            titleTop = stringResource(R.string.intro_page3_title_top),
            titleAccent = stringResource(R.string.intro_page3_title_accent),
            description = stringResource(R.string.intro_page3_desc),
            highlights = listOf(
                stringResource(R.string.intro_page3_chip1),
                stringResource(R.string.intro_page3_chip2),
                stringResource(R.string.intro_page3_chip3)
            ),
            icon = Icons.Rounded.EmojiEvents
        )
    )

    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val isLastPage = pagerState.currentPage == pages.lastIndex

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Branding & Skip Action
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(LimeAccentMuted)
                            .border(1.dp, LimeAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                            contentDescription = stringResource(R.string.brand_icon_cd),
                            tint = LimeAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Row(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${stringResource(R.string.brand_walking)} ",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.brand_together),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = LimeAccent,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LanguagePickerChip(
                        currentLanguage = currentLanguage,
                        onClick = { showLanguagePicker = true }
                    )
                    TextButton(
                        onClick = onContinueToSignUp,
                        modifier = Modifier.testTag("intro_skip_button")
                    ) {
                        Text(
                            text = stringResource(R.string.action_skip),
                            style = MaterialTheme.typography.labelLarge,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Pager Slides
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { pageIndex ->
                val page = pages[pageIndex]
                IntroSlideBody(
                    page = page,
                    pageIndex = pageIndex
                )
            }

            // Bottom Indicator + CTA Controls
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Animated Page Indicators
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(pages.size) { index ->
                        val selected = pagerState.currentPage == index
                        val pillWidth by animateDpAsState(
                            targetValue = if (selected) 28.dp else 8.dp,
                            animationSpec = tween(250),
                            label = "indicatorWidth"
                        )
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .width(pillWidth)
                                .clip(CircleShape)
                                .background(if (selected) LimeAccent else PanelBorder)
                        )
                    }
                }

                Button(
                    onClick = {
                        if (isLastPage) {
                            onContinueToSignUp()
                        } else {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("intro_next_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LimeAccent,
                        contentColor = OnLimeDark
                    )
                ) {
                    Text(
                        text = stringResource(
                            if (isLastPage) R.string.action_get_started else R.string.action_continue
                        ),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                }

                TextButton(
                    onClick = onGoToSignIn,
                    modifier = Modifier.testTag("intro_signin_link")
                ) {
                    Text(
                        text = stringResource(R.string.intro_have_account),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Text(
                        text = stringResource(R.string.intro_sign_in),
                        style = MaterialTheme.typography.labelLarge,
                        color = LimeAccent
                    )
                }
            }
        }
    }

    if (showLanguagePicker) {
        LanguagePickerDialog(
            currentLanguage = currentLanguage,
            onSelectLanguage = onSelectLanguage,
            onDismiss = { showLanguagePicker = false }
        )
    }
}

@Composable
private fun IntroSlideBody(
    page: IntroPageContent,
    pageIndex: Int
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Custom Vector + Canvas Athletic Graphic
        Box(
            modifier = Modifier
                .size(216.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            LimeAccent.copy(alpha = 0.22f),
                            Color.Transparent
                        )
                    ),
                    radius = size.minDimension * 0.5f
                )

                val outerStroke = 10.dp.toPx()
                val inset = outerStroke / 2f + 12.dp.toPx()
                drawArc(
                    color = CharcoalElevated,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    style = Stroke(width = outerStroke)
                )

                val sweep = when (pageIndex) {
                    0 -> 235f
                    1 -> 290f
                    else -> 340f
                }
                drawArc(
                    color = LimeAccent,
                    startAngle = -115f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    style = Stroke(width = outerStroke, cap = StrokeCap.Round)
                )
            }

            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(CharcoalPanel)
                    .border(1.5.dp, LimeAccent.copy(alpha = 0.65f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = page.icon,
                    contentDescription = null,
                    tint = LimeAccent,
                    modifier = Modifier.size(46.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        Text(
            text = page.eyebrow,
            style = MaterialTheme.typography.labelMedium,
            color = LimeAccent,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = page.titleTop,
            style = MaterialTheme.typography.displayLarge,
            color = TextPrimary,
            textAlign = TextAlign.Center
        )
        Text(
            text = page.titleAccent,
            style = MaterialTheme.typography.displayLarge,
            color = LimeAccent,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = page.description,
            style = MaterialTheme.typography.bodyLarge,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        Spacer(modifier = Modifier.height(20.dp))

        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            page.highlights.forEach { chip ->
                Surface(
                    shape = RoundedCornerShape(50),
                    color = CharcoalPanel,
                    border = BorderStroke(1.dp, PanelBorder)
                ) {
                    Text(
                        text = chip,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}
