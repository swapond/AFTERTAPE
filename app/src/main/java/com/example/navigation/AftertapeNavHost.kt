package com.example.navigation

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.core.AppContainer
import com.example.feature.camera.CameraScreen
import com.example.feature.camera.CameraViewModel
import com.example.feature.editor.EditorScreen
import com.example.feature.editor.EditorViewModel
import com.example.feature.gallery.ArchiveScreen
import com.example.feature.gallery.ArchiveViewModel
import com.example.feature.settings.SettingsScreen
import com.example.feature.settings.SettingsViewModel
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object AftertapeRoutes {
    const val ROUTE_CAMERA = "camera"
    const val ROUTE_ARCHIVE = "archive"
    const val ROUTE_SETTINGS = "settings"
    const val ROUTE_EDITOR_PATTERN = "editor?uri={uri}&isVideo={isVideo}"

    fun editorRoute(uri: Uri, isVideo: Boolean): String {
        val encoded = URLEncoder.encode(uri.toString(), StandardCharsets.UTF_8.toString())
        return "editor?uri=$encoded&isVideo=$isVideo"
    }
}

@Composable
fun AftertapeNavHost(container: AppContainer) {
    val navController = rememberNavController()
    val application = LocalContext.current.applicationContext as Application

    val factory = remember(container, application) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(CameraViewModel::class.java) -> CameraViewModel(application, container) as T
                modelClass.isAssignableFrom(ArchiveViewModel::class.java) -> ArchiveViewModel(application, container) as T
                modelClass.isAssignableFrom(EditorViewModel::class.java) -> EditorViewModel(application, container) as T
                modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(application, container) as T
                else -> error("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = AftertapeRoutes.ROUTE_CAMERA,
    ) {
        composable(AftertapeRoutes.ROUTE_CAMERA) {
            val vm: CameraViewModel = viewModel(factory = factory)
            CameraScreen(
                viewModel = vm,
                onOpenArchive = { navController.navigate(AftertapeRoutes.ROUTE_ARCHIVE) },
                onOpenSettings = { navController.navigate(AftertapeRoutes.ROUTE_SETTINGS) },
            )
        }

        composable(AftertapeRoutes.ROUTE_ARCHIVE) {
            val vm: ArchiveViewModel = viewModel(factory = factory)
            ArchiveScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onEditMedia = { uri, isVideo ->
                    navController.navigate(AftertapeRoutes.editorRoute(uri, isVideo))
                },
            )
        }

        composable(
            route = AftertapeRoutes.ROUTE_EDITOR_PATTERN,
            arguments = listOf(
                navArgument("uri") { type = NavType.StringType; defaultValue = "" },
                navArgument("isVideo") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { backStackEntry ->
            val rawUri = backStackEntry.arguments?.getString("uri").orEmpty()
            val decoded = runCatching {
                URLDecoder.decode(rawUri, StandardCharsets.UTF_8.toString())
            }.getOrDefault(rawUri)
            val isVideo = backStackEntry.arguments?.getBoolean("isVideo") ?: false
            val vm: EditorViewModel = viewModel(factory = factory)
            EditorScreen(
                uri = Uri.parse(decoded),
                isVideo = isVideo,
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onExported = { navController.popBackStack() },
            )
        }

        composable(AftertapeRoutes.ROUTE_SETTINGS) {
            val vm: SettingsViewModel = viewModel(factory = factory)
            SettingsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
