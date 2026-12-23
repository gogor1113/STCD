package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val DevVaultColorScheme = darkColorScheme(
    primary = VaultPrimary,
    onPrimary = VaultOnAccent,
    primaryContainer = VaultSurfaceHeader,
    onPrimaryContainer = VaultPrimary,
    secondary = VaultSecondary,
    onSecondary = VaultOnAccent,
    secondaryContainer = VaultSurfaceElevated,
    onSecondaryContainer = VaultTextPrimary,
    tertiary = VaultSuccess,
    onTertiary = VaultOnAccent,
    background = VaultBg,
    onBackground = VaultTextPrimary,
    surface = VaultSurface,
    onSurface = VaultTextPrimary,
    surfaceVariant = VaultSurfaceElevated,
    onSurfaceVariant = VaultTextSecondary,
    surfaceContainerLowest = VaultBgDeep,
    surfaceContainerLow = VaultSurfaceCode,
    surfaceContainer = VaultSurface,
    surfaceContainerHigh = VaultSurfaceElevated,
    surfaceContainerHighest = VaultSurfaceHeader,
    outline = VaultBorder,
    outlineVariant = VaultBorderStrong,
    error = VaultDanger,
    onError = VaultOnAccent,
)

private val DevVaultShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun DevVaultTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = DevVaultColorScheme,
        typography = DevVaultTypography,
        shapes = DevVaultShapes,
        content = content,
    )
}
