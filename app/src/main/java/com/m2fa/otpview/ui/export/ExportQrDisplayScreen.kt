package com.m2fa.otpview.ui.export

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.m2fa.otpview.migration.QrBitmapGenerator
import com.m2fa.otpview.ui.theme.OtpColors

/**
 * Displays exported Google Authenticator migration QR codes on a bright white surface
 * for maximum camera readability (matching Reference Image 6).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportQrDisplayScreen(
    qrUris: List<String>,
    onDone: () -> Unit
) {
    var currentIndex by remember { mutableIntStateOf(0) }
    val total = qrUris.size.coerceAtLeast(1)
    val safeIndex = currentIndex.coerceIn(0, total - 1)
    val currentUri = qrUris.getOrNull(safeIndex)
    val qrBitmap = remember(currentUri) {
        currentUri?.let { QrBitmapGenerator.generate(it, sizePx = 760) }
    }

    Scaffold(
        containerColor = Color(0xFFFAFAFA),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "m2FA",
                        color = Color(0xFF141817),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Kembali",
                            tint = Color(0xFF141817)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFFFAFAFA)
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Red security banner matching Reference Image 6
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFE54842))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Layar ini berisi secret. Jangan screenshot.",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = "QR ${safeIndex + 1} dari $total",
                color = Color(0xFF4F5654),
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium
            )

            Spacer(modifier = Modifier.height(20.dp))

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
                shadowElevation = 6.dp,
                modifier = Modifier.size(268.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR Ekspor ${safeIndex + 1}",
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text("Gagal membuat QR", color = OtpColors.DangerRed)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (total > 1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(total) { idx ->
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    if (idx == safeIndex) OtpColors.MintPrimaryDark
                                    else Color(0xFFD0D5D3)
                                )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (safeIndex > 0) currentIndex = safeIndex - 1
                    },
                    enabled = safeIndex > 0,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, Color(0xFFC8CECC)),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(
                        text = "Sebelumnya",
                        color = if (safeIndex > 0) Color(0xFF1F2523) else Color(0xFFA0A7A5)
                    )
                }

                Button(
                    onClick = {
                        if (safeIndex < total - 1) {
                            currentIndex = safeIndex + 1
                        } else {
                            onDone()
                        }
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OtpColors.MintPrimaryDark,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(
                        text = if (safeIndex < total - 1) "Berikutnya" else "Selesai",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
