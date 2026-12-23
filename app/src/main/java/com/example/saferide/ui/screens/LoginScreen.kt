package com.example.saferide.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.saferide.ui.components.NoticeBannerCard
import com.example.saferide.ui.components.SafeRideBrandHeader
import com.example.saferide.ui.components.SafeRideCard
import com.example.saferide.ui.components.SafeRideTextField
import com.example.saferide.ui.theme.SafeRideBackground
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideError
import com.example.saferide.ui.theme.SafeRideErrorContainer
import com.example.saferide.ui.theme.SafeRideNavy
import com.example.saferide.ui.theme.SafeRideOutline
import com.example.saferide.ui.theme.SafeRideSecondaryText
import com.example.saferide.ui.theme.SafeRideSuccess
import com.example.saferide.ui.theme.SafeRideTheme
import com.example.saferide.ui.viewmodel.LoginUiState

/**
 * Login screen backed by Firebase Authentication with loading and error states.
 */
@Composable
fun LoginScreen(
    uiState: LoginUiState,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onTogglePasswordVisibility: () -> Unit,
    onSubmitLogin: () -> Unit,
    onOpenForgotPassword: () -> Unit,
    onDismissForgotPassword: () -> Unit,
    onResetEmailChange: (String) -> Unit,
    onSubmitPasswordReset: () -> Unit,
    onNavigateToSignup: () -> Unit,
    onContinueInPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current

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
                .padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Column {
                SafeRideBrandHeader()
                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = "Welcome Back",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Sign in to access your rider profile and hazard alerts.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f)
                )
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
                        value = uiState.email,
                        onValueChange = onEmailChange,
                        enabled = !uiState.isLoading,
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
                        enabled = !uiState.isLoading,
                        label = "Password",
                        placeholder = "Minimum 6 characters",
                        leadingIcon = Icons.Rounded.Lock,
                        errorMessage = uiState.passwordError,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        onImeAction = {
                            focusManager.clearFocus()
                            onSubmitLogin()
                        },
                        isPassword = true,
                        isPasswordVisible = uiState.isPasswordVisible,
                        onTogglePasswordVisibility = onTogglePasswordVisibility
                    )

                    Box(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Forgot password?",
                            style = MaterialTheme.typography.labelLarge,
                            color = SafeRideNavy,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .clickable(enabled = !uiState.isLoading) {
                                    onOpenForgotPassword()
                                }
                                .padding(vertical = 4.dp)
                        )
                    }

                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            onSubmitLogin()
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
                                text = "Signing In...",
                                style = MaterialTheme.typography.titleMedium
                            )
                        } else {
                            Text(
                                text = "Log In",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }

                    if (uiState.authError != null) {
                        NoticeBannerCard(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Sign In Failed",
                            message = uiState.authError,
                            accentColor = SafeRideError,
                            containerColor = SafeRideErrorContainer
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
                    text = "Don't have an account?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SafeRideSecondaryText
                )
                TextButton(
                    onClick = onNavigateToSignup,
                    enabled = !uiState.isLoading
                ) {
                    Text(
                        text = "Sign Up",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = SafeRideNavy
                    )
                }
            }

            SafeRideCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Want to inspect the layout without signing in? Preview Mode does not sign into an account.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText,
                        textAlign = TextAlign.Center
                    )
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

    if (uiState.showForgotPasswordDialog) {
        AlertDialog(
            onDismissRequest = onDismissForgotPassword,
            title = {
                Text(
                    text = "Reset Password",
                    color = SafeRideDarkNavy
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter your account email and Firebase will send password reset instructions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText
                    )
                    SafeRideTextField(
                        value = uiState.resetEmail,
                        onValueChange = onResetEmailChange,
                        enabled = !uiState.isResetLoading,
                        label = "Email",
                        placeholder = "rider@example.com",
                        leadingIcon = Icons.Rounded.Email,
                        errorMessage = uiState.resetEmailError,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                        onImeAction = onSubmitPasswordReset
                    )
                    if (uiState.resetErrorMessage != null) {
                        Text(
                            text = uiState.resetErrorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = SafeRideError
                        )
                    }
                    if (uiState.resetSuccessMessage != null) {
                        Text(
                            text = uiState.resetSuccessMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = SafeRideSuccess
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onSubmitPasswordReset,
                    enabled = !uiState.isResetLoading
                ) {
                    Text(
                        text = if (uiState.isResetLoading) "Sending..." else "Send Email",
                        color = SafeRideNavy,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissForgotPassword) {
                    Text(
                        text = "Close",
                        color = SafeRideSecondaryText
                    )
                }
            },
            containerColor = Color.White
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun LoginScreenPreview() {
    SafeRideTheme {
        LoginScreen(
            uiState = LoginUiState(),
            onEmailChange = {},
            onPasswordChange = {},
            onTogglePasswordVisibility = {},
            onSubmitLogin = {},
            onOpenForgotPassword = {},
            onDismissForgotPassword = {},
            onResetEmailChange = {},
            onSubmitPasswordReset = {},
            onNavigateToSignup = {},
            onContinueInPreview = {}
        )
    }
}
