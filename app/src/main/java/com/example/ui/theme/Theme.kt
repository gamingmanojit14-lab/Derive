package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val GoogleLightColorScheme = lightColorScheme(
    primary = GoogleLightPrimary,
    onPrimary = GoogleLightOnPrimary,
    primaryContainer = GoogleLightPrimaryContainer,
    onPrimaryContainer = GoogleLightOnPrimaryContainer,
    secondary = GoogleLightPrimary,
    onSecondary = GoogleLightOnPrimary,
    secondaryContainer = GoogleLightSurfaceContainerHigh,
    onSecondaryContainer = GoogleLightOnSurface,
    background = GoogleLightBackground,
    onBackground = GoogleLightOnSurface,
    surface = GoogleLightSurface,
    onSurface = GoogleLightOnSurface,
    surfaceVariant = GoogleLightSurfaceContainer,
    onSurfaceVariant = GoogleLightOnSurfaceVariant,
    surfaceContainerLowest = GoogleLightBackground,
    surfaceContainerLow = GoogleLightSurfaceContainer,
    surfaceContainer = GoogleLightSurfaceContainer,
    surfaceContainerHigh = GoogleLightSurfaceContainerHigh,
    surfaceContainerHighest = GoogleLightSurfaceContainerHigh,
    outline = GoogleLightOutline,
    outlineVariant = GoogleLightOutlineVariant,
    error = GoogleLightError
)

private val GoogleDarkColorScheme = darkColorScheme(
    primary = GoogleDarkPrimary,
    onPrimary = GoogleDarkOnPrimary,
    primaryContainer = GoogleDarkPrimaryContainer,
    onPrimaryContainer = GoogleDarkOnPrimaryContainer,
    secondary = GoogleDarkPrimary,
    onSecondary = GoogleDarkOnPrimary,
    secondaryContainer = GoogleDarkSurfaceContainerHigh,
    onSecondaryContainer = GoogleDarkOnSurface,
    background = GoogleDarkBackground,
    onBackground = GoogleDarkOnSurface,
    surface = GoogleDarkSurface,
    onSurface = GoogleDarkOnSurface,
    surfaceVariant = GoogleDarkSurfaceContainer,
    onSurfaceVariant = GoogleDarkOnSurfaceVariant,
    surfaceContainerLowest = GoogleDarkBackground,
    surfaceContainerLow = GoogleDarkSurfaceContainer,
    surfaceContainer = GoogleDarkSurfaceContainer,
    surfaceContainerHigh = GoogleDarkSurfaceContainerHigh,
    surfaceContainerHighest = GoogleDarkSurfaceContainerHigh,
    outline = GoogleDarkOutline,
    outlineVariant = GoogleDarkOutlineVariant,
    error = GoogleDarkError
)

@Composable
fun PhotoVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> GoogleDarkColorScheme
        else -> GoogleLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PhotoVaultTypography,
        content = content
    )
}
