// Always meticulous in everyhthing to minimize the case
// Be honest in everything
// Be meticulous in everything
// Dont replace or delete code, coment and explain what and why, the write your change below
/*
 * VoidTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.theme.VoidTuneCharcoalBrush

/**
 * VoidTune Splash Screen — simple fade design.
 *
 * The cropped launcher tile artwork ([R.drawable.voidtune_splash_icon])
 * sits centered on the charcoal gradient backdrop (VoidTuneCharcoalBrush:
 * splash color #0A1E1B at the top fading into charcoal black, shared with
 * the app-wide background and the adaptive icon background), with the
 * "VoidTune" wordmark fading in beneath it. The wordmark uses the same
 * UnifrakturCook Gothic font, size, and letter spacing as the sidebar
 * (drawer) brand header, so the splash and sidebar speak with one voice.
 *
 * Replaces the previous luxury design (canvas soundwave ripples,
 * orbital ring, breathing emblem scale, Gothic UnifrakturCook title,
 * and the "RESONANT SOUND HORIZON" subtitle on a 2,200ms timer):
 * the ambient loops made cold start feel slow and busy next to the
 * plain home screen, and the seal emblem clashed with the new
 * default launcher tile. The icon now matches the launcher icon
 * exactly, both layers use the same 200dp size and backdrop color
 * so there is no visible jump, and the whole sequence finishes in
 * ~1.5s. Tap still skips instantly.
 */
@Composable
fun VoidTuneSplashScreen(
    visible: Boolean,
    onAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(400)),
        modifier = modifier,
    ) {
        // Safety timeout: ensure transition completes even if device has animation restrictions
        LaunchedEffect(Unit) {
            delay(1500)
            onAnimationFinished()
        }

        // Same Gothic wordmark font as the sidebar (drawer) brand header
        val unifrakturCookFont = remember { FontFamily(Font(R.font.unifrakturcook)) }

        // Entrance animation states: icon fades/scales in, wordmark fades in below it
        val iconAlpha = remember { Animatable(0f) }
        val iconScale = remember { Animatable(0.92f) }
        val titleAlpha = remember { Animatable(0f) }
        val titleSlideY = remember { Animatable(24f) } // px, subtle rise while fading in

        LaunchedEffect(Unit) {
            launch {
                iconAlpha.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
            }
            launch {
                iconScale.animateTo(1f, tween(550, easing = FastOutSlowInEasing))
            }
            launch {
                delay(350)
                titleAlpha.animateTo(1f, tween(500, easing = FastOutSlowInEasing))
            }
            launch {
                delay(350)
                titleSlideY.animateTo(0f, tween(500, easing = FastOutSlowInEasing))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(VoidTuneCharcoalBrush)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {
                    onAnimationFinished()
                },
            contentAlignment = Alignment.Center,
        ) {
            // Offset lifts the icon center to the screen center, matching
            // the centered icon in the window splash background layer.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.offset(y = (-28).dp),
            ) {
                // Launcher tile artwork (same image as the default app icon)
                Image(
                    painter = painterResource(R.drawable.voidtune_splash_icon),
                    contentDescription = "VoidTune",
                    modifier = Modifier
                        .size(200.dp)
                        .graphicsLayer {
                            alpha = iconAlpha.value
                            scaleX = iconScale.value
                            scaleY = iconScale.value
                        },
                    contentScale = ContentScale.Fit,
                )

                Spacer(modifier = Modifier.height(20.dp))

                // Wordmark fading in beneath the icon
                Text(
                    text = "VoidTune",
                    fontFamily = unifrakturCookFont,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                    color = Color.White,
                    modifier = Modifier.graphicsLayer {
                        alpha = titleAlpha.value
                        translationY = titleSlideY.value
                    },
                )
            }
        }
    }
}
