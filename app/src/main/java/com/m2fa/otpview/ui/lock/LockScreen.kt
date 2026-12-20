package com.m2fa.otpview.ui.lock

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.m2fa.otpview.security.DeviceSecurityStatus
import com.m2fa.otpview.ui.components.BrandShieldKeyLogo
import com.m2fa.otpview.ui.theme.OtpColors

@Composable
fun LockScreen(
    deviceSecurityStatus: DeviceSecurityStatus,
    allowWithoutDeviceLock: Boolean,
    onRequestAuth: (onError: (String) -> Unit) -> Unit,
    onContinueWithoutLock: () -> Unit
) {
    val context = LocalContext.current
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(deviceSecurityStatus) {
        if (deviceSecurityStatus == DeviceSecurityStatus.SECURE_AVAILABLE) {
            onRequestAuth { msg -> errorMessage = msg }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0A1612),
                        OtpColors.DarkBg,
                        Color(0xFF091A15)
                    )
                )
            )
            .padding(horizontal = 28.dp, vertical = 48.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BrandShieldKeyLogo(size = 96.dp)
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "m2FA",
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Authenticator Pribadi",
                style = MaterialTheme.typography.bodyLarge,
                color = OtpColors.DarkTextSecondary
            )

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = errorMessage ?: "",
                    color = OtpColors.DangerRed,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }

            if (deviceSecurityStatus == DeviceSecurityStatus.NO_DEVICE_LOCK) {
                Spacer(modifier = Modifier.height(24.dp))
                Surface(
                    color = OtpColors.WarningBgDark,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = OtpColors.WarningAmber,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "Perangkat belum memiliki kunci layar (PIN/pola/biometrik). Sangat disarankan mengaktifkan kunci layar demi keamanan kode OTP.",
                            color = Color(0xFFE7C67A),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (deviceSecurityStatus == DeviceSecurityStatus.SECURE_AVAILABLE) {
                Button(
                    onClick = {
                        errorMessage = null
                        onRequestAuth { msg -> errorMessage = msg }
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OtpColors.MintPrimary,
                        contentColor = OtpColors.MintOnPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fingerprint,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Buka dengan Biometrik",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                TextButton(
                    onClick = {
                        errorMessage = null
                        onRequestAuth { msg -> errorMessage = msg }
                    }
                ) {
                    Text(
                        text = "Gunakan PIN perangkat",
                        color = OtpColors.DarkTextSecondary,
                        textDecoration = TextDecoration.Underline,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                if (allowWithoutDeviceLock) {
                    Button(
                        onClick = onContinueWithoutLock,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OtpColors.MintPrimary,
                            contentColor = OtpColors.MintOnPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                    ) {
                        Text(
                            text = "Lanjutkan ke m2FA",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
                TextButton(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                    }
                ) {
                    Text(
                        text = "Atur Kunci Layar Perangkat",
                        color = OtpColors.MintPrimary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
