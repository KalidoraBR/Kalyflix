package com.nuvio.tv.ui.components

import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.core.util.firstGraphemeOrNull

@Composable
fun ProfileAvatarCircle(
    name: String,
    colorHex: String,
    modifier: Modifier = Modifier,
    size: Dp = 80.dp,
    isSelected: Boolean = false,
    avatarImageUrl: String? = null,
    imageCrossfade: Boolean = true,
    shape: Shape = CircleShape,
    fallbackIcon: ImageVector? = null
) {
    val avatarColor = runCatching { Color(android.graphics.Color.parseColor(colorHex)) }
        .getOrDefault(NuvioPrimitives.blue500)
    val initial = name.firstGraphemeOrNull()?.uppercase() ?: "?"
    val fontSize = (size.value * 0.4f).sp
    val context = LocalContext.current
    val imageRequest = remember(context, avatarImageUrl, imageCrossfade) {
        avatarImageUrl?.let {
            ImageRequest.Builder(context)
                .data(it)
                .crossfade(imageCrossfade)
                .build()
        }
    }

    var imageLoaded by remember(avatarImageUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(avatarColor, shape)
            .then(
                if (isSelected) {
                    Modifier.border(3.dp, Color.White, shape)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        // Shown until the picture is really there, so a missing or broken one is never an empty square.
        if (!imageLoaded) {
            if (fallbackIcon != null) {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.72f)
                )
            } else {
                Text(
                    text = initial,
                    color = Color.White,
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = name,
                modifier = Modifier
                    .size(size)
                    .clip(shape),
                contentScale = ContentScale.Crop,
                onSuccess = { imageLoaded = true },
                onError = { imageLoaded = false }
            )
        }
    }
}
