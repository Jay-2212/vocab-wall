package com.jaybharti.vocabwall.ui

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.jaybharti.vocabwall.appGraph
import com.jaybharti.vocabwall.ui.about.AboutScreen
import com.jaybharti.vocabwall.ui.home.HomeScreen
import com.jaybharti.vocabwall.ui.onboarding.OnboardingScreen
import com.jaybharti.vocabwall.ui.theme.VocabColors
import com.jaybharti.vocabwall.ui.theme.VocabWallTheme
import com.jaybharti.vocabwall.ui.words.WordsScreen

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val WORDS = "words"
    const val ABOUT = "about"
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK),
        )

        // Tiny prefs read; decides the first screen.
        val start = if (appGraph.settings.current().onboardingDone) Routes.HOME else Routes.ONBOARDING

        setContent {
            VocabWallTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(VocabColors.Black),
                ) {
                    VocabWallNavHost(startDestination = start)
                }
            }
        }
    }
}

private const val NAV_FADE_IN_MS = 280
private const val NAV_FADE_OUT_MS = 200

@Composable
private fun VocabWallNavHost(
    startDestination: String,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = Modifier
            .fillMaxSize()
            .background(VocabColors.Black),
        enterTransition = { fadeIn(tween(NAV_FADE_IN_MS)) },
        exitTransition = { fadeOut(tween(NAV_FADE_OUT_MS)) },
        popEnterTransition = { fadeIn(tween(NAV_FADE_IN_MS)) },
        popExitTransition = { fadeOut(tween(NAV_FADE_OUT_MS)) },
    ) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onFinished = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(Routes.HOME) {
            HomeScreen(
                onOpenWords = { navController.navigate(Routes.WORDS) { launchSingleTop = true } },
                onOpenAbout = { navController.navigate(Routes.ABOUT) { launchSingleTop = true } },
            )
        }
        composable(Routes.WORDS) {
            WordsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() })
        }
    }
}
