package com.example.saferide.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.saferide.data.model.CommunityContributionPreferences
import com.example.saferide.data.model.CommunityIntelligenceStatus
import com.example.saferide.data.model.RoadConditionMonitorState
import com.example.saferide.data.model.RoadConditionMonitoringPreferences
import com.example.saferide.data.model.SpeechRatePreset
import com.example.saferide.data.model.UserProfile
import com.example.saferide.data.model.VoiceAlertPreferences
import com.example.saferide.ui.components.SafeRideCard
import com.example.saferide.ui.components.StatusPill
import com.example.saferide.ui.theme.SafeRideBackground
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideError
import com.example.saferide.ui.theme.SafeRideGold
import com.example.saferide.ui.theme.SafeRideGoldSoft
import com.example.saferide.ui.theme.SafeRideNavy
import com.example.saferide.ui.theme.SafeRideNavyTint
import com.example.saferide.ui.theme.SafeRideOutline
import com.example.saferide.ui.theme.SafeRideSecondaryText
import com.example.saferide.ui.theme.SafeRideSuccess
import com.example.saferide.ui.theme.SafeRideTheme
import com.example.saferide.ui.viewmodel.SessionMode
import com.example.saferide.ui.viewmodel.SessionUiState
import java.text.DateFormat
import java.util.Date

/**
 * Settings tab showing authenticated account details or Preview Mode state,
 * logout control, unconfigured future modules, and app info.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    sessionState: SessionUiState,
    voiceAlertPreferences: VoiceAlertPreferences = VoiceAlertPreferences(),
    onVoiceAlertsEnabledChange: (Boolean) -> Unit = {},
    onSpeechRatePresetChange: (SpeechRatePreset) -> Unit = {},
    roadConditionPreferences: RoadConditionMonitoringPreferences = RoadConditionMonitoringPreferences(),
    roadConditionMonitorState: RoadConditionMonitorState = RoadConditionMonitorState(),
    onRoadConditionMonitoringChange: (Boolean) -> Unit = {},
    communityPreferences: CommunityContributionPreferences = CommunityContributionPreferences(),
    communityStatus: CommunityIntelligenceStatus = CommunityIntelligenceStatus(),
    onCommunityContributionChange: (Boolean) -> Unit = {},
    onTriggerCommunitySync: () -> Unit = {},
    onRetryProfile: () -> Unit,
    onSignOut: () -> Unit,
    onGoToSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val authMode = sessionState.mode as? SessionMode.Authenticated
    var showContributionConsentDialog by remember { mutableStateOf(false) }
    val formattedCreatedAt = remember(sessionState.userProfile?.createdAtMillis) {
        sessionState.userProfile?.createdAtMillis?.let { millis ->
            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SafeRideBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = SafeRideDarkNavy
            )
            Text(
                text = "Account, safety preferences, and app details",
                style = MaterialTheme.typography.bodySmall,
                color = SafeRideSecondaryText
            )
        }

        // Account section
        SafeRideCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (authMode != null) {
                    val displayName = sessionState.userProfile?.name?.ifBlank { null }
                        ?: "Signed-In Rider"
                    val displayEmail = sessionState.userProfile?.email?.ifBlank { null }
                        ?: authMode.email.orEmpty()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SafeRideNavyTint),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = SafeRideNavy,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = SafeRideDarkNavy
                            )
                            Text(
                                text = displayEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText
                            )
                        }
                        StatusPill(
                            label = "Signed In",
                            dotColor = SafeRideSuccess,
                            backgroundColor = SafeRideGoldSoft,
                            textColor = SafeRideDarkNavy
                        )
                    }

                    if (sessionState.isProfileLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = SafeRideNavy
                            )
                            Text(
                                text = "Syncing Firestore profile...",
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText
                            )
                        }
                    } else if (sessionState.isProfileMissing) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Firestore profile not found.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRetryProfile) {
                                Text("Retry", color = SafeRideNavy)
                            }
                        }
                    } else if (sessionState.profileError != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = sessionState.profileError,
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideError,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRetryProfile) {
                                Text("Retry", color = SafeRideNavy)
                            }
                        }
                    } else if (formattedCreatedAt != null) {
                        Text(
                            text = "Member since $formattedCreatedAt",
                            style = MaterialTheme.typography.bodySmall,
                            color = SafeRideSecondaryText
                        )
                    }

                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.2.dp, SafeRideError.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = SafeRideError
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Log Out",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SafeRideNavyTint),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = SafeRideNavy,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Rider Account",
                                style = MaterialTheme.typography.titleMedium,
                                color = SafeRideDarkNavy
                            )
                            Text(
                                text = "Not signed in (Preview Mode)",
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText
                            )
                        }
                        StatusPill(
                            label = "Offline",
                            dotColor = SafeRideGold,
                            backgroundColor = SafeRideGoldSoft,
                            textColor = SafeRideDarkNavy
                        )
                    }

                    OutlinedButton(
                        onClick = onGoToSignIn,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.2.dp, SafeRideOutline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = SafeRideNavy
                        )
                    ) {
                        Text(
                            text = "Go to Sign In Screen",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        // Voice hazard alerts preferences
        Text(
            text = "Voice Hazard Alerts",
            style = MaterialTheme.typography.titleLarge,
            color = SafeRideDarkNavy
        )

        SafeRideCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SafeRideNavyTint),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = SafeRideNavy,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Voice Warnings (Text-to-Speech)",
                            style = MaterialTheme.typography.titleSmall,
                            color = SafeRideDarkNavy
                        )
                        Text(
                            text = if (voiceAlertPreferences.voiceAlertsEnabled) {
                                "ON • Spoken alerts at ~200 m and ~75 m ahead"
                            } else {
                                "OFF • Visual hazard detection remains active"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = SafeRideSecondaryText
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = voiceAlertPreferences.voiceAlertsEnabled,
                        onCheckedChange = onVoiceAlertsEnabledChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SafeRideDarkNavy,
                            checkedTrackColor = SafeRideGold,
                            uncheckedThumbColor = SafeRideSecondaryText,
                            uncheckedTrackColor = SafeRideBackground
                        )
                    )
                }

                HorizontalDivider(color = SafeRideOutline)

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Speech Rate",
                        style = MaterialTheme.typography.labelLarge,
                        color = SafeRideDarkNavy
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SpeechRatePreset.entries.forEach { preset ->
                            val selected = voiceAlertPreferences.speechRatePreset == preset
                            FilterChip(
                                selected = selected,
                                enabled = voiceAlertPreferences.voiceAlertsEnabled,
                                onClick = { onSpeechRatePresetChange(preset) },
                                label = { Text(preset.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SafeRideGoldSoft,
                                    selectedLabelColor = SafeRideDarkNavy,
                                    containerColor = SafeRideBackground,
                                    labelColor = SafeRideNavy
                                )
                            )
                        }
                    }
                }
            }
        }

        // Road condition monitoring setting
        Text(
            text = "Road Condition Monitoring",
            style = MaterialTheme.typography.titleLarge,
            color = SafeRideDarkNavy
        )

        SafeRideCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SafeRideNavyTint),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sensors,
                        contentDescription = null,
                        tint = SafeRideNavy,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Accelerometer Road Monitoring",
                        style = MaterialTheme.typography.titleSmall,
                        color = SafeRideDarkNavy
                    )
                    Text(
                        text = when {
                            !roadConditionMonitorState.isSensorAvailable ->
                                "Unsupported • Accelerometer sensor not detected on this device"
                            roadConditionPreferences.monitoringEnabled ->
                                "ON • Records unverified impact/roughness observations during rides"
                            else ->
                                "OFF • GPS hazard detection & voice alerts continue independently"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = roadConditionMonitorState.isSensorAvailable && roadConditionPreferences.monitoringEnabled,
                    enabled = roadConditionMonitorState.isSensorAvailable,
                    onCheckedChange = onRoadConditionMonitoringChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = SafeRideDarkNavy,
                        checkedTrackColor = SafeRideGold,
                        uncheckedThumbColor = SafeRideSecondaryText,
                        uncheckedTrackColor = SafeRideBackground
                    )
                )
            }
        }

        // Community Hazard Intelligence & Privacy Consent
        Text(
            text = "Community Hazard Intelligence",
            style = MaterialTheme.typography.titleLarge,
            color = SafeRideDarkNavy
        )

        SafeRideCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SafeRideNavyTint),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PrivacyTip,
                            contentDescription = null,
                            tint = SafeRideNavy,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Contribute anonymous road observations",
                            style = MaterialTheme.typography.titleSmall,
                            color = SafeRideDarkNavy
                        )
                        Text(
                            text = if (communityPreferences.contributeAnonymousObservations) {
                                "ON • Eligible impact/roughness events queued pseudonymously when GPS ≤ 30 m"
                            } else {
                                "OFF (Default) • Sensor observations remain strictly local on this device"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = SafeRideSecondaryText
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = communityPreferences.contributeAnonymousObservations,
                        onCheckedChange = { wantsEnabled ->
                            if (wantsEnabled) {
                                showContributionConsentDialog = true
                            } else {
                                onCommunityContributionChange(false)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SafeRideDarkNavy,
                            checkedTrackColor = SafeRideGold,
                            uncheckedThumbColor = SafeRideSecondaryText,
                            uncheckedTrackColor = SafeRideBackground
                        )
                    )
                }

                Text(
                    text = "Only discrete event metadata (location with ≤ 30 m accuracy, severity, speed/heading scalar, timestamp, and pseudonymous IDs) is ever contributed. Emails, phone numbers, raw accelerometer streams, and complete GPS tracks are never uploaded. Disabling stops future uploads immediately.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SafeRideSecondaryText
                )

                HorizontalDivider(color = SafeRideOutline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Synced Community Hazards: ${communityStatus.syncedCommunityHazardCount} (${communityStatus.confirmedCommunityHazardCount} confirmed)",
                            style = MaterialTheme.typography.bodySmall,
                            color = SafeRideDarkNavy
                        )
                        Text(
                            text = "Queued uploads: ${communityStatus.queuedObservationCount} • ${communityStatus.lastSyncMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SafeRideSecondaryText
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onTriggerCommunitySync,
                        enabled = !communityStatus.isSyncing,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SafeRideNavy)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudSync,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (communityStatus.isSyncing) "Syncing" else "Sync")
                    }
                }
            }
        }

        // Safety & sensor modules
        Text(
            text = "Safety & Sensor Modules",
            style = MaterialTheme.typography.titleLarge,
            color = SafeRideDarkNavy
        )

        SafeRideCard {
            Column(modifier = Modifier.padding(16.dp)) {
                SettingsStatusRow(
                    icon = Icons.Rounded.GpsFixed,
                    title = "Android Location Services",
                    status = "Active during rides via foreground GPS service"
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = SafeRideOutline
                )
                SettingsStatusRow(
                    icon = Icons.Rounded.Sensors,
                    title = "Accelerometer Road Observation",
                    status = roadConditionMonitorState.statusMessage
                )
            }
        }

        // About section
        SafeRideCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = SafeRideNavy,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "About SafeRide",
                        style = MaterialTheme.typography.titleMedium,
                        color = SafeRideDarkNavy
                    )
                }
                Text(
                    text = "SafeRide v1.0 • Firebase Auth & Profiles",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SafeRideDarkNavy
                )
                Text(
                    text = "Package: com.example.saferide",
                    style = MaterialTheme.typography.bodySmall,
                    color = SafeRideSecondaryText
                )
            }
        }
    }

    if (showContributionConsentDialog) {
        AlertDialog(
            onDismissRequest = { showContributionConsentDialog = false },
            title = {
                Text(
                    text = "Contribute Anonymous Observations?",
                    style = MaterialTheme.typography.titleLarge,
                    color = SafeRideDarkNavy
                )
            },
            text = {
                Text(
                    text = "When enabled while signed in, SafeRide queues eligible impact and rough-road events with GPS accuracy ≤ 30 m using pseudonymous rider & ride IDs so the backend can identify recurring hazards across riders.\n\n" +
                        "Never uploaded: email address, phone number, personal ride history, continuous accelerometer streams, or full GPS tracks.\n\n" +
                        "You can disable this anytime to stop future uploads. Previously uploaded anonymous observations are retained in backend hazard aggregation unless removed by a deletion process.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SafeRideSecondaryText
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showContributionConsentDialog = false
                        onCommunityContributionChange(true)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SafeRideNavy,
                        contentColor = Color.White
                    )
                ) {
                    Text("Enable Contribution")
                }
            },
            dismissButton = {
                TextButton(onClick = { showContributionConsentDialog = false }) {
                    Text("Keep OFF", color = SafeRideSecondaryText)
                }
            }
        )
    }
}

@Composable
private fun SettingsStatusRow(
    icon: ImageVector,
    title: String,
    status: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SafeRideNavyTint),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SafeRideNavy,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = SafeRideDarkNavy
            )
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = SafeRideSecondaryText
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenAuthenticatedPreview() {
    SafeRideTheme {
        SettingsScreen(
            sessionState = SessionUiState(
                mode = SessionMode.Authenticated(uid = "uid-1", email = "alex@saferide.com"),
                userProfile = UserProfile(
                    uid = "uid-1",
                    name = "Alex Rivera",
                    email = "alex@saferide.com"
                )
            ),
            onRetryProfile = {},
            onSignOut = {},
            onGoToSignIn = {}
        )
    }
}
