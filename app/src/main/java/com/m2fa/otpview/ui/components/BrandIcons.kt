package com.m2fa.otpview.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.m2fa.otpview.R

/**
 * m2FA brand shield logo displayed on Lock Screen.
 */
@Composable
fun BrandShieldKeyLogo(
    modifier: Modifier = Modifier,
    size: Dp = 96.dp
) {
    Image(
        painter = painterResource(id = R.drawable.m2fa_logo),
        contentDescription = "Logo m2FA",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size)
    )
}

/**
 * Clean service monogram badge used in Export / Preview rows.
 */
@Composable
fun ServiceBadge(
    issuer: String,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp
) {
    val label = (issuer.ifBlank { name }).trim()
    val initial = label.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val bgColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    val fgColor = MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = fgColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
