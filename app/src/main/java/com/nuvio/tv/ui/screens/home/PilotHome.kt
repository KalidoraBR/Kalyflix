package com.nuvio.tv.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.LocalPilotHome

// KALYFLIX: layout "Piloto". Tudo o que for redesenhado na tela inicial passa
// por aqui, para os outros layouts continuarem como no Nuvio original.

/** Espaco entre a barra lateral fina e o primeiro card (so o necessario para o foco). */
internal val PilotRowStart: Dp = 16.dp

@Composable
internal fun pilotRowStart(default: Dp): Dp =
    if (LocalPilotHome.current) PilotRowStart else default
