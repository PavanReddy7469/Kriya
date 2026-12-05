package com.pavan.kriya.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pavan.kriya.ui.components.GlassCard
import com.pavan.kriya.ui.components.KriyaOrb
import com.pavan.kriya.ui.components.OrbState
import com.pavan.kriya.ui.theme.KriyaColors
import kotlinx.coroutines.launch

data class OnboardingStep(
    val title: String,
    val reason: String,
    val isDone: Boolean,
    val actionLabel: String,
    val onGrant: () -> Unit
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(
    steps: List<OnboardingStep>,
    reduceAnimations: Boolean,
    onSkip: () -> Unit,
    onFinish: () -> Unit
) {
    // Steps + 1 final "Kriya is ready" page
    val totalPages = steps.size + 1
    val pagerState = rememberPagerState(pageCount = { totalPages })
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Step ${pagerState.currentPage + 1} of $totalPages",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = onSkip,
                modifier = Modifier.sizeIn(minHeight = 48.dp)
            ) {
                Text("Skip")
            }
        }

        LinearProgressIndicator(
            progress = { (pagerState.currentPage + 1).toFloat() / totalPages.toFloat() },
            modifier = Modifier.fillMaxWidth()
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f)
        ) { page ->
            if (page < steps.size) {
                val step = steps[page]
                GlassCard(
                    reduceAnimations = reduceAnimations,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        OnboardingIllustration(index = page)

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = step.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            if (step.isDone) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Done",
                                    tint = KriyaColors.Green
                                )
                            }
                        }

                        Text(
                            text = step.reason,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Button(
                            onClick = step.onGrant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .sizeIn(minHeight = 48.dp)
                        ) {
                            Text(if (step.isDone) "Granted" else step.actionLabel)
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    KriyaOrb(
                        state = OrbState.SUCCESS,
                        size = 160.dp,
                        reduceAnimations = reduceAnimations
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = "Kriya is ready",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "100% offline. No internet permission.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (pagerState.currentPage > 0) {
                OutlinedButton(
                    onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) } },
                    modifier = Modifier
                        .weight(1f)
                        .sizeIn(minHeight = 48.dp)
                ) {
                    Text("Back")
                }
            }
            Button(
                onClick = {
                    if (pagerState.currentPage < totalPages - 1) {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    } else {
                        onFinish()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .sizeIn(minHeight = 48.dp)
            ) {
                Text(if (pagerState.currentPage < totalPages - 1) "Next" else "Get Started")
            }
        }
    }
}

@Composable
private fun OnboardingIllustration(index: Int) {
    val accent = when (index % 3) {
        0 -> KriyaColors.Indigo
        1 -> KriyaColors.Violet
        else -> KriyaColors.Cyan
    }
    Canvas(modifier = Modifier.size(96.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(
            brush = Brush.radialGradient(listOf(accent.copy(alpha = 0.35f), accent.copy(alpha = 0.05f))),
            radius = size.minDimension * 0.45f,
            center = c
        )
        drawCircle(
            color = accent,
            radius = size.minDimension * 0.28f,
            center = c,
            style = Stroke(width = 4.dp.toPx())
        )
    }
}
