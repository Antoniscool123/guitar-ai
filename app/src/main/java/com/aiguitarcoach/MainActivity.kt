package com.aiguitarcoach

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.ui.appViewModel
import com.aiguitarcoach.ui.components.AmbientGlassBackdrop
import com.aiguitarcoach.ui.coach.CoachScreen
import com.aiguitarcoach.ui.coach.CoachViewModel
import com.aiguitarcoach.ui.exercises.ExerciseGeneratorViewModel
import com.aiguitarcoach.ui.navigation.AppDestination
import com.aiguitarcoach.ui.navigation.FloatingNavBar
import com.aiguitarcoach.ui.navigation.MainNavDestination
import com.aiguitarcoach.ui.practice.PracticeScreen
import com.aiguitarcoach.ui.practice.PracticeViewModel
import com.aiguitarcoach.ui.progress.ProgressScreen
import com.aiguitarcoach.ui.progress.ProgressViewModel
import com.aiguitarcoach.ui.settings.SettingsScreen
import com.aiguitarcoach.ui.settings.SettingsViewModel
import com.aiguitarcoach.ui.theme.GuitarCoachTheme
import com.aiguitarcoach.ui.tone.AmpSetupScreen
import com.aiguitarcoach.ui.tone.AmpToneViewModel
import com.aiguitarcoach.ui.tuner.TunerScreen
import com.aiguitarcoach.ui.tuner.TunerViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge med transparente systembarer (tema matcher mørk/lys).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        val container = (application as GuitarCoachApp).container

        setContent {
            val settings by container.settingsRepository.settingsFlow.collectAsState(
                initial = com.aiguitarcoach.data.AppSettings()
            )
            GuitarCoachTheme(
                themeMode = settings.themeMode,
                dynamicColor = false
            ) {
                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination?.route
                var lastMainDestination by remember { mutableStateOf(MainNavDestination.COACH) }

                val currentMain = AppDestination.mainFromRoute(currentRoute)
                if (AppDestination.isMainRoute(currentRoute)) {
                    lastMainDestination = currentMain
                }
                val isMainVisible = AppDestination.isMainRoute(currentRoute)

                val coachViewModel: CoachViewModel = appViewModel(key = "coach") { CoachViewModel(container) }
                val practiceViewModel: PracticeViewModel = appViewModel(key = "practice") { PracticeViewModel(container) }
                val exerciseGeneratorViewModel: ExerciseGeneratorViewModel =
                    appViewModel(key = "exerciseGenerator") { ExerciseGeneratorViewModel(container) }
                val tunerViewModel: TunerViewModel = appViewModel(key = "tuner") { TunerViewModel(container) }
                val ampToneViewModel: AmpToneViewModel = appViewModel(key = "tone") { AmpToneViewModel(container) }
                val progressViewModel: ProgressViewModel = appViewModel(key = "progress") { ProgressViewModel(container) }
                val settingsViewModel: SettingsViewModel = appViewModel(key = "settings") {
                    SettingsViewModel(container, applicationContext)
                }

                fun navigateMain(destination: MainNavDestination) {
                    if (currentRoute != destination.route) {
                        navController.navigate(destination.route) {
                            popUpTo(MainNavDestination.COACH.route) { saveState = false }
                            launchSingleTop = true
                            restoreState = false
                        }
                    }
                }

                fun openSettings() {
                    if (currentRoute != AppDestination.SETTINGS) {
                        navController.navigate(AppDestination.SETTINGS) { launchSingleTop = true }
                    }
                }

                fun openPracticeDirectly(exercise: Exercise?) {
                    if (exercise != null) practiceViewModel.startExercise(exercise)
                    practiceViewModel.loadLibrary()
                    navigateMain(MainNavDestination.PRACTICE)
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    // Levende atmosfærisk baggrund under alle skærme (Liquid Glass).
                    AmbientGlassBackdrop(
                        activeTabIndex = (if (isMainVisible) currentMain else lastMainDestination).ordinal
                    )
                    NavHost(
                        navController = navController,
                        startDestination = MainNavDestination.COACH.route,
                        modifier = Modifier.fillMaxSize(),
                        enterTransition = {
                            fadeIn(animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)) +
                                slideInVertically(
                                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                    initialOffsetY = { it / 24 }
                                )
                        },
                        exitTransition = {
                            fadeOut(animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)) +
                                slideOutVertically(
                                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                                    targetOffsetY = { -it / 24 }
                                )
                        },
                        popEnterTransition = {
                            fadeIn(animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)) +
                                slideInVertically(
                                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                    initialOffsetY = { it / 24 }
                                )
                        },
                        popExitTransition = {
                            fadeOut(animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)) +
                                slideOutVertically(
                                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                                    targetOffsetY = { -it / 24 }
                                )
                        }
                    ) {
                        composable(MainNavDestination.COACH.route) {
                            CoachScreen(
                                viewModel = coachViewModel,
                                generatorViewModel = exerciseGeneratorViewModel,
                                onOpenSettings = { openSettings() },
                                onPracticeExercise = { exercise -> openPracticeDirectly(exercise) },
                                onStartExercise = {
                                    val exercise = coachViewModel.state.value.todaysExercise
                                    openPracticeDirectly(exercise)
                                }
                            )
                        }
                        composable(MainNavDestination.PRACTICE.route) {
                            PracticeScreen(
                                viewModel = practiceViewModel,
                                generatorViewModel = exerciseGeneratorViewModel,
                                container = container,
                                onGetCoaching = { session ->
                                    coachViewModel.askAboutSession(session)
                                    navigateMain(MainNavDestination.COACH)
                                },
                                onOpenProgressImport = {
                                    progressViewModel.setShowImport(true)
                                    navigateMain(MainNavDestination.PROGRESS)
                                }
                            )
                        }
                        composable(MainNavDestination.TUNER.route) {
                            TunerScreen(viewModel = tunerViewModel)
                        }
                        composable(MainNavDestination.TONE.route) {
                            AmpSetupScreen(
                                viewModel = ampToneViewModel,
                                onOpenSettings = { openSettings() }
                            )
                        }
                        composable(MainNavDestination.PROGRESS.route) {
                            ProgressScreen(
                                viewModel = progressViewModel,
                                onPracticeExercise = { exercise -> openPracticeDirectly(exercise) },
                                onOpenSettings = { openSettings() },
                                onOpenPractice = { navigateMain(MainNavDestination.PRACTICE) }
                            )
                        }
                        composable(AppDestination.SETTINGS) {
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }

                    FloatingNavBar(
                        currentDestination = if (isMainVisible) currentMain else lastMainDestination,
                        onSelect = { destination -> navigateMain(destination) },
                        modifier = Modifier.align(Alignment.BottomCenter),
                        visible = isMainVisible,
                        isAiStreaming = coachViewModel.state.collectAsState().value.isStreaming
                    )
                }
            }
        }
    }
}
