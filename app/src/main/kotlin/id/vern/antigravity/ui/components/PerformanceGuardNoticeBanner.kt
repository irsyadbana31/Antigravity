package id.vern.antigravity.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.vern.antigravity.R
import id.vern.antigravity.service.PerformanceStatusSnapshot

/**
 * Non-intrusive auto-notice banner shown in Chat and Settings when Performance Mode is ON,
 * but Shizuku is disconnected (e.g. after reboot) or Transsion TranHiber reverted to "third"
 * (non-whitelisted) after an XOS update.
 */
@Composable
fun PerformanceGuardNoticeBanner(
    snapshot: PerformanceStatusSnapshot,
    onReapplyShizuku: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tuning = snapshot.shizukuTuning

    val shizukuDisconnected = snapshot.enabled &&
        !tuning.shizukuAvailable &&
        tuning.errorSummary != "Shizuku disabled"
    val tranHiberReverted = snapshot.enabled &&
        tuning.tranHiberSupported &&
        !tuning.tranHiberWhitelisted &&
        tuning.tranHiberAppType != null

    val issueKey = when {
        shizukuDisconnected && tranHiberReverted -> "both:${tuning.tranHiberAppType}"
        shizukuDisconnected -> "shizuku:${tuning.errorSummary ?: "down"}"
        tranHiberReverted -> "tranhiber:${tuning.tranHiberAppType}"
        else -> ""
    }

    var dismissedIssueKey by rememberSaveable { mutableStateOf("") }
    val visible = issueKey.isNotEmpty() && dismissedIssueKey != issueKey

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier
    ) {
        val warningColor = Color(0xFFF59E0B)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = warningColor.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, warningColor.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = warningColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            shizukuDisconnected && tranHiberReverted -> stringResource(R.string.perf_notice_both_title)
                            shizukuDisconnected -> stringResource(R.string.perf_notice_shizuku_title)
                            else -> stringResource(R.string.perf_notice_tranhiber_title)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { dismissedIssueKey = issueKey },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when {
                        shizukuDisconnected && tranHiberReverted -> stringResource(
                            R.string.perf_notice_both_body,
                            tuning.tranHiberAppType ?: "third"
                        )
                        shizukuDisconnected -> stringResource(R.string.perf_notice_shizuku_body)
                        else -> stringResource(
                            R.string.perf_notice_tranhiber_body,
                            tuning.tranHiberAppType ?: "third"
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp
                )

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (shizukuDisconnected) {
                        OutlinedButton(
                            onClick = onReapplyShizuku,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.perf_notice_btn_recheck),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (tranHiberReverted) {
                        OutlinedButton(
                            onClick = {
                                try {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null)
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(intent)
                                } catch (_: Exception) {}
                            },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.perf_notice_btn_battery),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (onOpenSettings != null) {
                        TextButton(
                            onClick = onOpenSettings,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.nav_item_settings),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
