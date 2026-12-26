/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import timber.log.Timber

private const val DEVELOPER_PAGE_URL = "https://moezaq.vercel.app/"
private const val DEVELOPER_PAGE_HOST = "moezaq.vercel.app"

// [VoidTune Diagnostic: temporary, remove after About WebView freeze is solved]
// Injected at page start/finish: records whether JS timers actually fire.
private const val VT_PROBE_INJECT =
    "window.__vt={t0:Date.now(),fired:false};" +
        "setTimeout(function(){window.__vt.fired=true;window.__vt.t1=Date.now();},700);"

// Runs a few seconds after load and reports page state via the VTProbe bridge.
private const val VT_PROBE_COLLECT =
    "(function(){try{" +
        "var g=function(id){return document.getElementById(id);};" +
        "var pc=g('about-photo-card'),hc=g('about-hero-card'),tb=g('topbar-44'),bi=g('bg-image');" +
        "var pr=window.__vt||{};" +
        "var rect=function(el){if(!el)return'null';var b=el.getBoundingClientRect();" +
        "return Math.round(b.x)+','+Math.round(b.y)+' '+Math.round(b.width)+'x'+Math.round(b.height);};" +
        "var cs=function(el){if(!el)return'null';var x=getComputedStyle(el);" +
        "return x.display+'/'+x.visibility+'/op='+x.opacity+'/fi='+x.filter;};" +
        "var desc=function(el){if(!el)return'null';var c='';try{c=String(el.className).split(' ')[0];}" +
        "catch(e){c='svg';}return el.tagName.toLowerCase()+'#'+(el.id||'-')+'.'+c;};" +
        "var pb=pc?pc.getBoundingClientRect():null;" +
        "var cx=pb?Math.round(pb.x+pb.width/2):0,cy=pb?Math.round(pb.y+pb.height/2):0;" +
        "var vv=window.visualViewport;" +
        "var db=g('drawer-backdrop'),lb=g('lightbox-comms');" +
        "var lines=[" +
        "'vis='+document.visibilityState+' timerFired='+pr.fired," +
        "'photoRect='+rect(pc)+' '+cs(pc)," +
        "'heroRect='+rect(hc)," +
        "'bgRect='+rect(bi)+' '+cs(bi)," +
        "'shellRect='+rect(g('content-shell'))," +
        "'topAtPhoto('+cx+','+cy+')='+desc(document.elementFromPoint(cx,cy))," +
        "'drawerBd op='+(db?getComputedStyle(db).opacity:'-')+' pe='+(db?getComputedStyle(db).pointerEvents:'-')," +
        "'lightbox op='+(lb?getComputedStyle(lb).opacity:'-')+' pe='+(lb?getComputedStyle(lb).pointerEvents:'-')," +
        "'vvScale='+(vv?vv.scale:'-')+' vvOff='+(vv?(Math.round(vv.offsetTop)+','+Math.round(vv.offsetLeft)):'-')," +
        "'pageOff='+Math.round(window.pageXOffset)+','+Math.round(window.pageYOffset)," +
        "'inner='+window.innerWidth+'x'+window.innerHeight" +
        "];" +
        "if(window.VTProbe){VTProbe.report(lines.join('\\n'));}" +
        "}catch(e){if(window.VTProbe){VTProbe.report('ERR '+e.message);}}})();"

/**
 * [VoidTune Patch: About Developer in-app WebView]
 *
 * The developer profile used to be bypassed straight into the system
 * browser. It now renders inline in this screen: same-host navigation
 * stays in the WebView, everything else (external sites, downloads,
 * tel:/mailto:) is handed to the system. Main-frame load failures swap
 * the WebView for a native retry state. App info/license/credits live
 * in the separate About VoidTune screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(navController: NavController) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var loadFailed by rememberSaveable { mutableStateOf(false) }
    val surfaceColor = MaterialTheme.colorScheme.surface
    // [VoidTune Diagnostic: temporary probe output, remove with VT_PROBE_*]
    var probeText by remember { mutableStateOf("") }
    val probeErrors = remember { mutableListOf<String>() }

    // Keep the WebView's JS timers/rAF running while this screen is
    // resumed and pause them with the lifecycle; without onResume the
    // page can sit loaded but never advance (e.g. reveal animations).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webView?.onResume()
                Lifecycle.Event.ON_PAUSE -> webView?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.about_developer),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(
                            painter = painterResource(R.drawable.arrow_back),
                            contentDescription = stringResource(R.string.back_button_desc),
                        )
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom),
                    ),
        ) {
            if (loadFailed) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.weight(1f))
                    Icon(
                        painter = painterResource(R.drawable.cloud_off),
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.about_developer_load_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = { loadFailed = false }) {
                        Text(stringResource(R.string.retry))
                    }
                    Spacer(Modifier.weight(1f))
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).also { created -> webView = created }.apply {
                            // Match the app background so the pre-load frame
                            // does not flash white over the charcoal theme.
                            setBackgroundColor(surfaceColor.toArgb())
                            // [VoidTune Diagnostic/Workaround: software compositing
                            // for this WebView. Probe shows DOM/style/timers all
                            // healthy but layers never paint on this device's
                            // GPU (Mali/WebView hardware-accel failure mode).
                            // Keep while diagnosing; may stay for this static page.
                            setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                            // [VoidTune Diagnostic: temporary JS probe bridge]
                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun report(text: String) {
                                        post {
                                            val errs = probeErrors.takeLast(4).joinToString("\n")
                                            probeText =
                                                (if (errs.isNotEmpty()) "netErr:\n$errs\n" else "") + text
                                            Timber.i("VTProbe:\n%s", probeText)
                                        }
                                    }
                                },
                                "VTProbe",
                            )
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                setSupportZoom(true)
                                // Mobile sites assume a device-width layout
                                // viewport; without these the page lays out
                                // at desktop width and content lands off-screen.
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                loadsImagesAutomatically = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                            }
                            webViewClient =
                                object : WebViewClient() {
                                    override fun onPageStarted(
                                        view: WebView?,
                                        url: String?,
                                        favicon: android.graphics.Bitmap?,
                                    ) {
                                        view?.evaluateJavascript(VT_PROBE_INJECT, null)
                                        // Fallback collect even if onPageFinished never fires.
                                        view?.postDelayed({
                                            view.evaluateJavascript(VT_PROBE_COLLECT, null)
                                        }, 6_000)
                                    }
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val url = request?.url ?: return false
                                        if (url.host == DEVELOPER_PAGE_HOST) return false
                                        openExternally(ctx, url)
                                        return true
                                    }

                                    override fun onPageFinished(
                                        view: WebView?,
                                        url: String?,
                                    ) {
                                        canGoBack = view?.canGoBack() == true
                                        view?.evaluateJavascript(VT_PROBE_INJECT, null)
                                        view?.postDelayed({
                                            view.evaluateJavascript(VT_PROBE_COLLECT, null)
                                        }, 3_500)
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?,
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            loadFailed = true
                                        } else {
                                            probeErrors.add("${request?.url} :: ${error?.description}")
                                            if (probeErrors.size > 8) probeErrors.removeAt(0)
                                        }
                                    }
                                }
                            setDownloadListener { downloadUrl, _, _, _, _ ->
                                openExternally(ctx, Uri.parse(downloadUrl))
                            }
                            loadUrl(DEVELOPER_PAGE_URL)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { released ->
                        if (webView === released) webView = null
                        released.removeJavascriptInterface("VTProbe")
                        released.stopLoading()
                        released.destroy()
                    },
                )
            }
            // [VoidTune Diagnostic: temporary probe readout, remove after fix]
            if (probeText.isNotEmpty()) {
                Text(
                    text = "DIAGNOSTIC (temporary)\n" + probeText,
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(8.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private fun openExternally(
    context: Context,
    uri: Uri,
) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: ActivityNotFoundException) {
    }
}
