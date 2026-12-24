package com.lirix.app.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Short messages of the app: a solid plate in the ink of the theme (its colours come from the inverse roles). */
@Composable
fun MatteSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) =
    SnackbarHost(state, modifier) { data -> Snackbar(data, shape = RoundedCornerShape(13.dp)) }
