package com.nuvio.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.theme.novoUnderline

// KALYFLIX: menu do layout Novo. Icones soltos numa faixa fina; o item atual ganha uma sublinha
// vermelha (embaixo do icone fechado, embaixo do nome aberto) e nada de caixa atras do foco.
val NovoSidebarWidth = 56.dp
val NovoSidebarOpenWidth = 360.dp

private val ItemHeight = 38.dp
private val IconSize = 19.dp
private val AvatarSize = 28.dp
private val LabelStart = 58.dp

internal fun Modifier.novoSidebarShade(expanded: Boolean): Modifier = background(
    if (expanded) {
        Brush.horizontalGradient(
            0f to Color.Black,
            0.5f to Color.Black.copy(alpha = 0.92f),
            1f to Color.Transparent
        )
    } else {
        Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.72f), 1f to Color.Transparent)
    }
)

@Composable
internal fun BoxScope.NovoSidebar(
    items: List<DrawerItem>,
    selectedRoute: String?,
    expanded: Boolean,
    focusRequesters: Map<String, FocusRequester>,
    onItemClick: (DrawerItem) -> Unit,
    profileName: String,
    profileColorHex: String,
    profileAvatarUrl: String?,
    onSwitchProfile: (() -> Unit)?
) {
    val (bottom, main) = items.partition { it.route == Screen.Settings.route }

    if (profileName.isNotEmpty()) {
        NovoSidebarProfile(
            name = profileName,
            colorHex = profileColorHex,
            avatarUrl = profileAvatarUrl,
            expanded = expanded,
            onClick = onSwitchProfile,
            modifier = Modifier.align(Alignment.TopStart).padding(top = 28.dp)
        )
    }
    Column(
        modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        main.forEach { item ->
            key(item.route) {
                NovoSidebarItem(item, item.route == selectedRoute, expanded, focusRequesters[item.route]) {
                    onItemClick(item)
                }
            }
        }
    }
    Column(modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 28.dp).fillMaxWidth()) {
        bottom.forEach { item ->
            key(item.route) {
                NovoSidebarItem(item, item.route == selectedRoute, expanded, focusRequesters[item.route]) {
                    onItemClick(item)
                }
            }
        }
    }
}

@Composable
private fun NovoSidebarItem(
    item: DrawerItem,
    selected: Boolean,
    expanded: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val color = if (focused || (selected && !expanded)) Color.White else Color.White.copy(alpha = 0.72f)
    Box(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .fillMaxWidth()
            .height(ItemHeight)
            .focusProperties { canFocus = expanded }
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .semantics {
                contentDescription = item.label
                role = Role.Tab
                this.selected = selected
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(modifier = Modifier.width(NovoSidebarWidth), contentAlignment = Alignment.Center) {
            DrawerItemIcon(
                iconRes = item.iconRes,
                icon = item.icon,
                tint = color,
                brush = null,
                modifier = Modifier
                    .then(if (selected && !expanded) Modifier.novoUnderline(offset = 7.dp) else Modifier)
                    .size(if (focused) IconSize + 2.dp else IconSize)
            )
        }
        if (expanded) {
            // A sublinha acompanha a largura do nome.
            Box(
                modifier = Modifier
                    .padding(start = LabelStart)
                    .then(if (selected) Modifier.novoUnderline(offset = 5.dp) else Modifier)
            ) {
                Text(
                    text = item.label,
                    color = color,
                    fontSize = 14.sp,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun NovoSidebarProfile(
    name: String,
    colorHex: String,
    avatarUrl: String?,
    expanded: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .focusProperties { canFocus = expanded && onClick != null }
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = onClick != null
            ) { onClick?.invoke() }
            .semantics { role = Role.Button },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(NovoSidebarWidth), contentAlignment = Alignment.Center) {
            ProfileAvatarCircle(
                name = name,
                colorHex = colorHex,
                size = AvatarSize,
                avatarImageUrl = avatarUrl,
                imageCrossfade = false,
                isSelected = focused,
                // The catalogue pictures are round drawings on a white square.
                shape = if (avatarUrl != null) CircleShape else NovoTokens.shape,
                fallbackIcon = Icons.Filled.Person
            )
        }
        if (expanded) {
            Spacer(modifier = Modifier.width(LabelStart - NovoSidebarWidth))
            Column {
                Text(
                    text = name,
                    color = if (focused) Color.White else Color.White.copy(alpha = 0.86f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (onClick != null) {
                    Text(
                        text = stringResource(R.string.novo_switch_profile),
                        color = if (focused) Color.White else NovoTokens.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
