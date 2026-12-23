package com.example.saferide

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SafeRideNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun splashNavigatesToLoginAndSupportsValidationAndPreviewNavigation() {
        // 1. Splash branding is displayed initially
        composeRule.onNodeWithText("SafeRide").assertIsDisplayed()
        composeRule.onNodeWithText("Ride Safe. Stay Aware.").assertIsDisplayed()

        // Wait for Splash -> Login transition (when no user is signed in)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Welcome Back").fetchSemanticsNodes().isNotEmpty()
        }

        // 2. Test Login input validation
        composeRule.onNodeWithText("Log In").performScrollTo().performClick()
        composeRule.onNodeWithText("Email address is required.").assertIsDisplayed()
        composeRule.onNodeWithText("Password is required.").assertIsDisplayed()

        // 3. Navigate to Signup and verify validation + back navigation
        composeRule.onNodeWithText("Sign Up").performScrollTo().performClick()
        composeRule.onNodeWithText("Create Account").assertIsDisplayed()
        composeRule.onNodeWithText("Sign Up").performScrollTo().performClick()
        composeRule.onNodeWithText("Full name is required.").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back to login").performClick()
        composeRule.onNodeWithText("Welcome Back").assertIsDisplayed()

        // 4. Navigate into Main 5-tab app in Preview Mode
        composeRule.onNodeWithText("Continue in Preview Mode").performScrollTo().performClick()
        composeRule.onNodeWithText("Welcome, Rider").assertIsDisplayed()
        composeRule.onNodeWithText("GPS: Not Connected").assertIsDisplayed()

        // Verify Start Ride in Preview Mode prompts for sign-in
        composeRule.onNodeWithText("Start Ride").performScrollTo().performClick()
        composeRule.onNodeWithText("Sign In Required").assertIsDisplayed()
        composeRule.onNodeWithText("OK").performClick()

        // 5. Navigate across all 5 bottom tabs
        composeRule.onNodeWithText("Map").performClick()
        composeRule.onNodeWithText("Hazard Map").assertIsDisplayed()

        composeRule.onNodeWithText("Report").performClick()
        composeRule.onNodeWithText("Report Hazard").assertIsDisplayed()

        composeRule.onNodeWithText("Activity").performClick()
        composeRule.onNodeWithText("No Recorded Rides Yet").assertIsDisplayed()

        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Not signed in (Preview Mode)").assertIsDisplayed()

        // Return to Sign In Screen from Settings
        composeRule.onNodeWithText("Go to Sign In Screen").performScrollTo().performClick()
        composeRule.onNodeWithText("Welcome Back").assertIsDisplayed()
    }
}
