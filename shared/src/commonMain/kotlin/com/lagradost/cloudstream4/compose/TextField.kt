package com.lagradost.cloudstream4.compose

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun BlackTextField(
    value: String,
    placeHolder : String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    showFocusOutline: Boolean = true,
    onValueChange: (String) -> Unit,
) {
    TextField(
        modifier = modifier.then(phoneCardBorder()).then(
            if (showFocusOutline) Modifier.focusOutline() else Modifier
        ),
        value = value,
        onValueChange = onValueChange,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        placeholder = {
            Text(text = placeHolder)
        },
        singleLine = singleLine,
        shape = if (LocalPhoneRoundedDesign.current) RoundedCornerShape(30.dp) else RoundedShape(),
        colors = Colors.blackTextField,
    )
}