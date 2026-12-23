package com.example.saferide.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.saferide.ui.components.NoticeBannerCard
import com.example.saferide.ui.components.SafeRideCard
import com.example.saferide.ui.components.SafeRideTextField
import com.example.saferide.ui.theme.SafeRideBackground
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideError
import com.example.saferide.ui.theme.SafeRideErrorContainer
import com.example.saferide.ui.theme.SafeRideGold
import com.example.saferide.ui.theme.SafeRideGoldSoft
import com.example.saferide.ui.theme.SafeRideNavy
import com.example.saferide.ui.theme.SafeRideOutline
import com.example.saferide.ui.theme.SafeRideSecondaryText
import com.example.saferide.ui.theme.SafeRideSuccess
import com.example.saferide.ui.theme.SafeRideTheme
import com.example.saferide.ui.viewmodel.SignupUiState

/**
 * Rider registration screen backed by Firebase Auth and Cloud Firestore `users/{uid}`.
 */
@Composable
fun SignupScreen(
    uiState: SignupUiState,
    onFullNameChange: (String) -> Unit,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onConfirmPasswordChange: (String) -> Unit,
    onTogglePasswordVisibility: () -> Unit,
    onToggleConfirmPasswordVisibility: () -> Unit,
    onSubmitSignup: () -> Unit,
    onRetrySaveProfile: () -> Unit,
    onContinueWithoutProfile: () -> Unit,
    onNavigateBackToLogin: () -> Unit,
    onContinueInPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val hasPendingProfileRetry = uiState.createdUidPendingProfile != null

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SafeRideBackground)
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(SafeRideDarkNavy, SafeRideNavy)
                    ),
                    shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
                )
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 20.dp)
        ) {
            Column {
                IconButton(
                    onClick = onNavigateBackToLogin,
                    enabled = !uiState.isLoading
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to login",
                        tint = SafeRideGold
                    )
                }
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(
                        text = "Create Account",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Join SafeRide to help map safer routes for riders.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SafeRideCard {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SafeRideTextField(
                        value = uiState.fullName,
                        onValueChange = onFullNameChange,
                        enabled = !uiState.isLoading && !hasPendingProfileRetry,
                        label = "Full Name",
                        placeholder = "Alex Rivera",
                        leadingIcon = Icons.Rounded.Person,
                        errorMessage = uiState.fullNameError,
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Next
                    )

                    SafeRideTextField(
                        value = uiState.email,
                        onValueChange = onEmailChange,
                        enabled = !uiState.isLoading && !hasPendingProfileRetry,
                        label = "Email",
                        placeholder = "rider@example.com",
                        leadingIcon = Icons.Rounded.Email,
                        errorMessage = uiState.emailError,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    )

                    SafeRideTextField(
                        value = uiState.password,
                        onValueChange = onPasswordChange,
                        enabled = !uiState.isLoading && !hasPendingProfileRetry,
                        label = "Password",
                        placeholder = "Minimum 6 characters",
                        leadingIcon = Icons.Rounded.Lock,
                        errorMessage = uiState.passwordError,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next,
                        isPassword = true,
                        isPasswordVisible = uiState.isPasswordVisible,
                        onTogglePasswordVisibility = onTogglePasswordVisibility
                    )

                    SafeRideTextField(
                        value = uiState.confirmPassword,
                        onValueChange = onConfirmPasswordChange,
                        enabled = !uiState.isLoading && !hasPendingProfileRetry,
                        label = "Confirm Password",
                        placeholder = "Re-enter your password",
                        leadingIcon = Icons.Rounded.Lock,
                        errorMessage = uiState.confirmPasswordError,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        onImeAction = {
                            focusManager.clearFocus()
                            if (!hasPendingProfileRetry) onSubmitSignup()
                        },
                        isPassword = true,
                        isPasswordVisible = uiState.isConfirmPasswordVisible,
                        onTogglePasswordVisibility = onToggleConfirmPasswordVisibility
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    if (!hasPendingProfileRetry) {
                        Button(
                            onClick = {
                                focusManager.clearFocus()
                                onSubmitSignup()
                            },
                            enabled = !uiState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SafeRideNavy,
                                contentColor = Color.White
                            )
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.2.dp,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Creating Account...",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            } else {
                                Text(
                                    text = "Sign Up",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }

                    if (uiState.authError != null) {
                        NoticeBannerCard(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Sign Up Failed",
                            message = uiState.authError,
                            accentColor = SafeRideError,
                            containerColor = SafeRideErrorContainer
                        )
                    }

                    if (uiState.profileSaveError != null) {
                        NoticeBannerCard(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Profile Save Error",
                            message = uiState.profileSaveError,
                            accentColor = SafeRideError,
                            containerColor = SafeRideErrorContainer
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onRetrySaveProfile,
                                enabled = !uiState.isLoading,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SafeRideNavy,
                                    contentColor = Color.White
                                )
                            ) {
                                Text("Retry Save")
                            }
                            OutlinedButton(
                                onClick = onContinueWithoutProfile,
                                enabled = !uiState.isLoading,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Continue")
                            }
                        }
                    }

                    if (uiState.successMessage != null) {
                        NoticeBannerCard(
                            icon = Icons.Rounded.CheckCircle,
                            title = "Success",
                            message = uiState.successMessage,
                            accentColor = SafeRideSuccess,
                            containerColor = SafeRideGoldSoft
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Already have an account?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SafeRideSecondaryText
                )
                TextButton(
                    onClick = onNavigateBackToLogin,
                    enabled = !uiState.isLoading
                ) {
                    Text(
                        text = "Log In",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = SafeRideNavy
                    )
                }
            }

            if (!hasPendingProfileRetry) {
                OutlinedButton(
                    onClick = onContinueInPreview,
                    enabled = !uiState.isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.2.dp, SafeRideOutline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = SafeRideDarkNavy
                    )
                ) {
                    Text(
                        text = "Continue in Preview Mode",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SignupScreenPreview() {
    SafeRideTheme {
        SignupScreen(
            uiState = SignupUiState(),
            onFullNameChange = {},
            onEmailChange = {},
            onPasswordChange = {},
            onConfirmPasswordChange = {},
            onTogglePasswordVisibility = {},
            onToggleConfirmPasswordVisibility = {},
            onSubmitSignup = {},
            onRetrySaveProfile = {},
            onContinueWithoutProfile = {},
            onNavigateBackToLogin = {},
            onContinueInPreview = {}
        )
    }
}
