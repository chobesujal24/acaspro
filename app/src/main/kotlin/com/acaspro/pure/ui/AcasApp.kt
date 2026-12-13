package com.acaspro.pure.ui

import android.app.Activity
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.acaspro.pure.AcasRuntime
import com.acaspro.pure.AcasView
import com.acaspro.pure.injection.SiteScope

@Composable
fun AcasApp(runtime: AcasRuntime) {
    var view by remember { mutableStateOf(AcasView.PLAY) }
    var site by remember { mutableStateOf(SiteScope.PlaySite.CHESS_COM) }
    var arrowsVisible by remember { mutableStateOf(true) }
    val activity = LocalContext.current as? Activity
    val controlPanelRequest by runtime.controlPanelRequest

    LaunchedEffect(controlPanelRequest) {
        if(controlPanelRequest > 0) view = AcasView.CONTROL_PANEL
    }

    BackHandler {
        if(view == AcasView.CONTROL_PANEL) {
            view = AcasView.PLAY
        } else if(!runtime.goBackInSite()) {
            activity?.finish()
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            ControlBar(
                view = view,
                site = site,
                arrowsVisible = arrowsVisible,
                onViewChange = { view = it },
                onSiteChange = {
                    site = it
                    runtime.loadSite(it)
                    view = AcasView.PLAY
                },
                onReload = { runtime.reload(view) },
                onToggleArrows = {
                    arrowsVisible = !arrowsVisible
                    runtime.setArrowsVisible(arrowsVisible)
                }
            )

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { runtime.guiWebView },
                    update = { webView ->
                        webView.visibility = if(view == AcasView.CONTROL_PANEL) View.VISIBLE else View.GONE
                    },
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(if(view == AcasView.CONTROL_PANEL) 1f else 0f)
                )
                AndroidView(
                    factory = { runtime.siteWebView },
                    update = { webView ->
                        webView.visibility = if(view == AcasView.PLAY) View.VISIBLE else View.GONE
                    },
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(if(view == AcasView.PLAY) 1f else 0f)
                )
            }
        }
    }

    for(popup in runtime.popups) {
        Dialog(
            onDismissRequest = { runtime.closePopup(popup.id) },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Sign in", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { runtime.closePopup(popup.id) }) { Text("Close") }
                    }
                    AndroidView(
                        factory = { popup.webView },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlBar(
    view: AcasView,
    site: SiteScope.PlaySite,
    arrowsVisible: Boolean,
    onViewChange: (AcasView) -> Unit,
    onSiteChange: (SiteScope.PlaySite) -> Unit,
    onReload: () -> Unit,
    onToggleArrows: () -> Unit
) {
    Surface(tonalElevation = 2.dp, shadowElevation = 2.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "A.C.A.S Pure",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp, end = 8.dp)
            )
            SmallButton(
                text = "Chess.com",
                selected = view == AcasView.PLAY && site == SiteScope.PlaySite.CHESS_COM,
                onClick = { onSiteChange(SiteScope.PlaySite.CHESS_COM) }
            )
            SmallButton(
                text = "Lichess",
                selected = view == AcasView.PLAY && site == SiteScope.PlaySite.LICHESS,
                onClick = { onSiteChange(SiteScope.PlaySite.LICHESS) }
            )
            Spacer(modifier = Modifier.width(2.dp))
            SmallButton(
                text = "A.C.A.S",
                selected = view == AcasView.CONTROL_PANEL,
                onClick = { onViewChange(AcasView.CONTROL_PANEL) }
            )
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onReload, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("Reload", style = MaterialTheme.typography.labelLarge)
            }
            TextButton(onClick = onToggleArrows, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(
                    text = if(arrowsVisible) "Hide Arrows" else "Show Arrows",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun SmallButton(text: String, selected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.height(34.dp).padding(horizontal = 2.dp),
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
        colors = if(selected) {
            ButtonDefaults.buttonColors()
        } else {
            ButtonDefaults.filledTonalButtonColors()
        }
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}
