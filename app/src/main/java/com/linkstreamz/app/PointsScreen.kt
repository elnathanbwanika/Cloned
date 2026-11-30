package com.linkstreamz.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.UUID

private const val DEMO_NEAR_ADDRESS = "demo-wallet-placeholder.near"
private const val DEMO_AD_DURATION_MS = 3_000L

@Composable
fun PointsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val wallet by PointsWallet.state.collectAsState()
    var nearAmount by rememberSaveable { mutableStateOf("1") }
    var transactionHash by rememberSaveable { mutableStateOf("") }
    var adRunning by rememberSaveable { mutableStateOf(false) }
    var adProgress by rememberSaveable { mutableStateOf(0f) }
    var message by remember { mutableStateOf<String?>(null) }
    var showAdFinished by remember { mutableStateOf(false) }
    var pendingAdClaimId by rememberSaveable { mutableStateOf<String?>(null) }
    var claimingAd by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { PointsWallet.init(context) }
    androidx.activity.compose.BackHandler(enabled = adRunning || showAdFinished) {
        adRunning = false
        showAdFinished = false
        pendingAdClaimId = null
    }
    LaunchedEffect(adRunning) {
        if (adRunning) {
            adProgress = 0f
            val ticks = 30
            repeat(ticks) { index ->
                delay(DEMO_AD_DURATION_MS / ticks)
                adProgress = (index + 1).toFloat() / ticks
            }
            if (pendingAdClaimId != null) {
                adRunning = false
                showAdFinished = true
            }
        }
    }

    val requestedPoints = remember(nearAmount) { PointsRules.pointsForNear(nearAmount) }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    Column(
        Modifier.fillMaxSize().background(LsColor.Bg),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconButton(Icons.Default.ArrowBack, "Back", onBack)
            Text("POINTS WALLET", modifier = Modifier.weight(1f).padding(start = 14.dp), color = LsColor.Text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 1.sp)
            AppIconButton(Icons.Default.Toll, "Points", {}, enabled = false)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                WalletCard(wallet.balance)
            }
            item {
                PointsPanel(title = "EARN POINTS", subtitle = "Demo ad reward: +${PointsRules.COMPLETED_AD_REWARD} points per completed ad") {
                    if (adRunning) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(progress = { adProgress }, color = LsColor.Accent, trackColor = LsColor.FillSubtle, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                            Text("Demo ad playing… ${((1f - adProgress) * DEMO_AD_DURATION_MS / 1000).toInt()}s", color = LsColor.TextDim, fontFamily = BodyFont, fontSize = 13.sp)
                        }
                    } else {
                        AppButton("Watch demo ad · +10", {
                            pendingAdClaimId = "demo-ad:${UUID.randomUUID()}"
                            adRunning = true
                        }, leadingIcon = Icons.Default.PlayArrow, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            item {
                PointsPanel(
                    title = "BUY WITH NEAR",
                    subtitle = "NEAR Protocol only · minimum 1 NEAR · 1 NEAR = ${PointsRules.POINTS_PER_NEAR} points",
                ) {
                    DemoNotice("DEMO ONLY · No real payment is sent or verified. The receiving address below is a placeholder.")
                    Spacer(Modifier.height(10.dp))
                    Text("Demo wallet address", color = LsColor.TextDim, fontFamily = MonoFont, fontSize = 11.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(DEMO_NEAR_ADDRESS, modifier = Modifier.weight(1f), color = LsColor.Text, fontFamily = MonoFont, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        AppIconButton(Icons.Default.ContentCopy, "Copy demo address", {
                            clipboard.setPrimaryClip(ClipData.newPlainText("Demo NEAR address", DEMO_NEAR_ADDRESS))
                            Toast.makeText(context, "Demo address copied", Toast.LENGTH_SHORT).show()
                        })
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = nearAmount,
                        onValueChange = { nearAmount = it.filter { c -> c.isDigit() || c == '.' }.take(16) },
                        label = { Text("NEAR amount (demo)") },
                        supportingText = { Text(requestedPoints?.let { "Would credit $it points after demo verification" } ?: "Enter at least 1 NEAR (up to 6 decimals)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LsColor.Accent,
                            unfocusedBorderColor = LsColor.TextDim.copy(alpha = .45f),
                            focusedTextColor = LsColor.Text,
                            unfocusedTextColor = LsColor.Text,
                            focusedLabelColor = LsColor.Accent,
                            unfocusedLabelColor = LsColor.TextDim,
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = transactionHash,
                        onValueChange = { transactionHash = it.take(80) },
                        label = { Text("Demo transaction hash") },
                        placeholder = { Text("DEMO-NEAR-0123456789AB") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LsColor.Accent,
                            unfocusedBorderColor = LsColor.TextDim.copy(alpha = .45f),
                            focusedTextColor = LsColor.Text,
                            unfocusedTextColor = LsColor.Text,
                            focusedLabelColor = LsColor.Accent,
                            unfocusedLabelColor = LsColor.TextDim,
                        ),
                    )
                    Spacer(Modifier.height(10.dp))
                    AppButton("Verify demo hash", {
                        val points = requestedPoints
                        if (points == null) {
                            message = "Minimum purchase is 1 NEAR."
                        } else {
                            when (PointsWallet.creditDemoNear(context, transactionHash, nearAmount)) {
                                is DemoCreditResult.Credited -> {
                                    message = "Demo verified: +$points points. No on-chain transaction was checked."
                                    transactionHash = ""
                                }
                                DemoCreditResult.Duplicate -> message = "That demo hash has already been used."
                                DemoCreditResult.InvalidHash -> message = "Invalid demo hash. Use DEMO-NEAR- followed by 12 hexadecimal characters."
                            }
                        }
                    }, enabled = requestedPoints != null && transactionHash.isNotBlank(), modifier = Modifier.fillMaxWidth())
                }
            }
            item {
                PointsPanel(title = "POINT COSTS", subtitle = "Points are deducted only when the action starts successfully.") {
                    CostLine("Movie download", PointsRules.MOVIE_DOWNLOAD)
                    CostLine("Movie streaming", PointsRules.MOVIE_STREAM)
                    CostLine("Highlight play or download", PointsRules.HIGHLIGHT_ACTION)
                    CostLine("Live sports event stream", PointsRules.EVENT_STREAM)
                    CostLine("Non-live events", PointsRules.LIVE_CHANNEL)
                    CostLine("Live TV", PointsRules.LIVE_CHANNEL)
                }
            }
            item {
                PointsPanel(title = "DEVICE WALLET", subtitle = "Local to this installation") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(wallet.deviceId.ifBlank { "Preparing device ID…" }, modifier = Modifier.weight(1f), color = LsColor.Text, fontFamily = MonoFont, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        AppIconButton(Icons.Default.ContentCopy, "Copy device ID", {
                            clipboard.setPrimaryClip(ClipData.newPlainText("Device ID", wallet.deviceId))
                            Toast.makeText(context, "Device ID copied", Toast.LENGTH_SHORT).show()
                        }, enabled = wallet.deviceId.isNotBlank())
                    }
                    Text("Clearing app storage or reinstalling resets this ID and the locally stored balance. In-place updates keep them.", color = LsColor.TextDim, fontFamily = BodyFont, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
            item {
                Text("RECENT ACTIVITY", color = LsColor.TextDim, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
            }
            if (wallet.transactions.isEmpty()) {
                item { Text("No points activity yet.", color = LsColor.TextDim, fontFamily = BodyFont, fontSize = 13.sp) }
            } else {
                items(wallet.transactions.take(30), key = { it.id }) { tx ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LsColor.Card).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(tx.reason, color = LsColor.Text, fontFamily = BodyFont, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(tx.timestampMs)), color = LsColor.TextDim, fontFamily = MonoFont, fontSize = 10.sp)
                        }
                        Text(if (tx.delta > 0) "+${tx.delta}" else tx.delta.toString(), color = if (tx.delta > 0) LsColor.Accent else LsColor.Text, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }
        }
    }

    if (showAdFinished) {
        AlertDialog(
            onDismissRequest = { showAdFinished = false },
            title = { Text("Demo ad complete") },
            text = { Text("This simulated ad has completed. Add 10 points to your local demo wallet?") },
            confirmButton = {
                TextButton(onClick = {
                    if (!claimingAd) {
                        claimingAd = true
                        val claimId = pendingAdClaimId
                        if (claimId == null) {
                            message = "No completed demo ad is available to claim."
                        } else {
                            when (PointsWallet.credit(context, claimId, PointsRules.COMPLETED_AD_REWARD, "Completed demo ad")) {
                                is CreditResult.Applied, is CreditResult.AlreadyApplied -> message = "+10 demo points added."
                                CreditResult.Invalid -> message = "Could not add demo points."
                            }
                            pendingAdClaimId = null
                        }
                        claimingAd = false
                        showAdFinished = false
                    }
                }) { Text("Claim +10") }
            },
            dismissButton = { TextButton(onClick = { showAdFinished = false; pendingAdClaimId = null }) { Text("Not now") } },
            containerColor = LsColor.Card,
            titleContentColor = LsColor.Text,
            textContentColor = LsColor.TextDim,
        )
    }
    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text("Points wallet") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } },
            containerColor = LsColor.Card,
            titleContentColor = LsColor.Text,
            textContentColor = LsColor.TextDim,
        )
    }
}

@Composable
private fun WalletCard(balance: Int) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LsColor.AccentDim)
            .border(1.dp, LsColor.Accent.copy(alpha = .35f), RoundedCornerShape(20.dp)).padding(20.dp),
    ) {
        Text("AVAILABLE POINTS", color = LsColor.TextDim, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.2.sp)
        Text(PointsRules.formatPoints(balance), color = LsColor.Text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 38.sp, modifier = Modifier.padding(top = 6.dp))
        Text("Local demo balance · not redeemable for cash", color = LsColor.TextDim, fontFamily = BodyFont, fontSize = 11.sp)
    }
}

@Composable
private fun PointsPanel(title: String, subtitle: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LsColor.Card)
            .border(1.dp, LsColor.TextDim.copy(alpha = .12f), RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = LsColor.Text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = .8.sp)
        Text(subtitle, color = LsColor.TextDim, fontFamily = BodyFont, fontSize = 11.sp)
        content()
    }
}

@Composable
private fun DemoNotice(text: String) {
    Text(text, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(LsColor.AccentDim).padding(10.dp), color = LsColor.Accent, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 10.sp)
}

@Composable
private fun CostLine(label: String, cost: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = LsColor.TextDim, fontFamily = BodyFont, fontSize = 12.sp)
        Text("$cost pts", color = LsColor.Text, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}
