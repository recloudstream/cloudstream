package com.lagradost.cloudstream4.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.FocusRequesterFactory.component1
import androidx.compose.ui.focus.FocusRequester.Companion.FocusRequesterFactory.component2
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.lagradost.cloudstream4.generated.resources.Res
import com.lagradost.cloudstream4.generated.resources.check
import com.mihon.material.padding
import org.jetbrains.compose.resources.painterResource

@Composable
fun ActionDialog(
    title: String,
    text: String,
    icon: Painter? = null,

    confirmText: String,
    dismissText: String,

    dismiss: () -> Unit,
    confirm: () -> Unit
) {
    AlertDialog(
        shape = if (LocalPhoneRoundedDesign.current) RoundedCornerShape(30.dp) else AlertDialogDefaults.shape,
        containerColor = if (LocalPhoneRoundedDesign.current) LocalSettingsDialogSurface.current ?: LocalPhoneCardColor.current ?: MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.background,
        modifier = phoneCardBorder(),
        onDismissRequest = dismiss,
        title = {
            if (icon == null) {
                Text(text = title)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painter = icon, modifier = Modifier.size(36.dp), contentDescription = null)
                    Spacer(modifier = Modifier.size(MaterialTheme.padding.medium))
                    Text(text = title)
                }
            }
        },
        text = {
            Text(text = text, modifier = Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            if (LocalSettingsDialogSurface.current != null) LocalSettingsDialogWindow.current()
            WhiteButton(text = confirmText, onClick = confirm)
        },
        dismissButton = {
            if (LocalPhoneRoundedDesign.current && LocalSettingsDialogSurface.current != null) {
                androidx.compose.material3.OutlinedButton(
                    onClick = dismiss,
                    shape = androidx.compose.foundation.shape.CircleShape,
                    border = androidx.compose.foundation.BorderStroke(1.dp, LocalPhoneCardStrokeColor.current ?: MaterialTheme.colorScheme.outlineVariant),
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground)
                ) { Text(dismissText) }
            } else BlackButton(text = dismissText, onClick = dismiss)
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SingleSelectDialog(
    modifier: Modifier = Modifier,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = MaterialTheme.colorScheme.background,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    icon: @Composable (() -> Unit)? = null,
    title: String? = null,
    properties: DialogProperties = DialogProperties(),
    /* visual */
    entries: List<String>,
    /* Selected keys used in entries */
    selectedIndex: Int,
    confirmText: String? = null,
    dismissText: String? = null,
    dismiss: () -> Unit,
    confirm: (Int) -> Unit
) {
    SingleSelectDialog(
        modifier = modifier,
        shape = shape,
        containerColor = containerColor,
        iconContentColor = iconContentColor,
        tonalElevation = tonalElevation,
        icon = icon,
        title = title,
        properties = properties,
        entries = entries.mapIndexed { index, string -> index to string }.associate { it },
        selectedKey = selectedIndex,
        confirmText = confirmText,
        dismissText = dismissText,
        dismiss = dismiss,
        confirm = confirm,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SingleSelectDialog(
    modifier: Modifier = Modifier,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = MaterialTheme.colorScheme.background,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    icon: @Composable (() -> Unit)? = null,
    title: String? = null,
    properties: DialogProperties = DialogProperties(),
    /* key - visual */
    entries: Map<out T, String>,
    /* Selected keys used in entries */
    selectedKey: T,
    confirmText: String? = null,
    dismissText: String? = null,
    dismiss: () -> Unit,
    confirm: (T) -> Unit,
    iconProvider: (@Composable (key: T, value: String) -> Unit)? = null
) {
    var selected by remember { mutableStateOf(selectedKey) }
    val selectedPainter = painterResource(Res.drawable.check)
    val (dismissFocus, confirmFocus) = remember { FocusRequester.createRefs() }

    AlertDialog(
        properties = properties,
        tonalElevation = tonalElevation,
        modifier = modifier.then(phoneCardBorder()),
        icon = icon,
        shape = if (LocalPhoneRoundedDesign.current) RoundedCornerShape(30.dp) else shape,
        iconContentColor = iconContentColor,
        containerColor = if (LocalPhoneRoundedDesign.current) LocalSettingsDialogSurface.current ?: LocalPhoneCardColor.current ?: containerColor else containerColor,
        onDismissRequest = dismiss,
        title = title?.let { { Text(text = it) } },
        text = {
            LazyColumn(modifier = if (LocalPhoneRoundedDesign.current && LocalSettingsDialogSurface.current != null)
                Modifier.heightIn(max = 360.dp) else Modifier) {
                entries.forEach { (key, value) ->
                    item(key = key) {
                        val isSelected = selected == key
                        SingleSelectionItem(
                            isSelected = isSelected,
                            key = key,
                            text = value,
                            iconProvider = iconProvider,
                            selectedPainter = selectedPainter,
                            modifier = Modifier.focusProperties {
                                start = dismissFocus
                                end = confirmFocus
                            }) {
                            if (confirmText == null) {
                                confirm(key)
                            } else {
                                selected = key
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (LocalSettingsDialogSurface.current != null) LocalSettingsDialogWindow.current()
            if (confirmText != null) {
                WhiteButton(
                    text = confirmText,
                    onClick = { confirm(selected) },
                    modifier = Modifier.focusRequester(confirmFocus)
                )
            }
        },
        dismissButton = {
            if (dismissText != null) {
                if (LocalPhoneRoundedDesign.current) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = dismiss,
                        modifier = Modifier.focusRequester(dismissFocus),
                        shape = androidx.compose.foundation.shape.CircleShape,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp, LocalPhoneCardStrokeColor.current ?: MaterialTheme.colorScheme.outlineVariant
                        ),
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onBackground
                        )
                    ) { Text(dismissText) }
                } else {
                    BlackButton(
                        text = dismissText,
                        onClick = dismiss,
                        modifier = Modifier.focusRequester(dismissFocus)
                    )
                }
            }
        }
    )
}

/*
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SinglePairSelectDialog(
    modifier: Modifier = Modifier,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = colors.background,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    icon: @Composable (() -> Unit)? = null,
    title: String? = null,
    properties: DialogProperties = DialogProperties(),
    /* key - visual */
    entries: Map<Pair<T, T>, String>,
    /* Selected keys used in entries */
    selectedKey: T,
    confirmText: String? = null,
    dismissText: String? = null,
    dismiss: () -> Unit,
    confirm: (T) -> Unit,
    iconProvider: (@Composable (key: T, value: String) -> Unit)? = null
) {
    val selected = remember { mutableStateOf(selectedKey) }

    AlertDialog(
        properties = properties,
        tonalElevation = tonalElevation,
        modifier = modifier.then(phoneCardBorder()),
        icon = icon,
        shape = if (LocalPhoneRoundedDesign.current) RoundedCornerShape(30.dp) else shape,
        iconContentColor = iconContentColor,
        containerColor = if (LocalPhoneRoundedDesign.current) LocalSettingsDialogSurface.current ?: LocalPhoneCardColor.current ?: containerColor else containerColor,
        onDismissRequest = dismiss,
        title = title?.let { { Text(text = it) } },
        text = {
            LazyColumn(modifier = if (LocalPhoneRoundedDesign.current && LocalSettingsDialogSurface.current != null)
                Modifier.heightIn(max = 360.dp) else Modifier) {
                entries.forEach { (keyPair, value) ->
                    item(key = keyPair) {
                        val (a, b) = keyPair
                        val isSelected = selected.value == a || selected.value == b

                        val painter = if (a == b)  {
                            R.drawable.ic_baseline_check_24_listview
                        } else if(selected.value == a) {
                            R.drawable.ic_baseline_arrow_downward_24
                        } else {
                            R.drawable.ic_baseline_arrow_upward_24
                        }

                        val nextKey = if (selected.value != a) a else b
                        SingleSelectionItem(
                            isSelected = isSelected,
                            key = nextKey,
                            text = value,
                            iconProvider = iconProvider,
                            selectIcon = painter
                        ) {
                            if (confirmText == null) {
                                confirm(nextKey)
                            } else {
                                selected.value = nextKey
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (LocalSettingsDialogSurface.current != null) LocalSettingsDialogWindow.current()
            if (confirmText != null) {
                Button(
                    onClick = {
                        confirm(selected.value)
                    },
                    colors = Colors.whiteButton
                ) { Text(text = confirmText) }
            }
        },
        dismissButton = {
            if (dismissText != null) {
                Button(
                    onClick = dismiss, colors = Colors.blackButton
                ) { Text(text = dismissText) }
            }
        }
    )
}*/

@Composable
fun <T> SingleSelectionItem(
    isSelected: Boolean,
    key: T,
    text: String,
    modifier: Modifier = Modifier,
    iconProvider: (@Composable (key: T, value: String) -> Unit)? = null,
    selectedPainter: Painter,
    onClick: () -> Unit,
) {
    val phone = LocalPhoneRoundedDesign.current
    val rowShape = RoundedCornerShape(30.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (phone) Modifier.padding(vertical = 4.dp).clip(rowShape)
                .background(LocalPhoneCardColor.current ?: MaterialTheme.colorScheme.surface)
                .border(1.dp, LocalPhoneCardStrokeColor.current ?: MaterialTheme.colorScheme.outlineVariant, rowShape)
                .sizeIn(minHeight = 54.dp) else Modifier.rounded())
            .clickable(
                onClick = onClick,
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (phone && LocalSettingsDialogSurface.current != null) {
            // Only Settings phone dialogs use the trailing check; shared dialogs
            // elsewhere and TV retain their existing indicator placement.
            Spacer(modifier = Modifier.size(16.dp))
            iconProvider?.invoke(key, text)
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isSelected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(vertical = 15.dp, horizontal = 8.dp)
            )
            if (isSelected) {
                Icon(
                    painter = selectedPainter,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            } else {
                Spacer(modifier = Modifier.size(24.dp))
            }
            Spacer(modifier = Modifier.size(16.dp))
        } else {
            if (isSelected) {
                Icon(
                    painter = selectedPainter,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onBackground
                )
                iconProvider?.invoke(key, text)
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(15.dp)
                )
            } else {
                Spacer(modifier = Modifier.size(24.dp))
                iconProvider?.invoke(key, text)
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(15.dp)
                )
            }
        }
    }
}

@Composable
private fun PhoneMultiSelectionItem(text: String, selected: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(30.dp)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(shape)
            .background(LocalPhoneCardColor.current ?: MaterialTheme.colorScheme.surface)
            .border(1.dp, LocalPhoneCardStrokeColor.current ?: MaterialTheme.colorScheme.outlineVariant, shape)
            .sizeIn(minHeight = 54.dp)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, modifier = Modifier.weight(1f).padding(vertical = 15.dp),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
        if (selected) {
            Icon(
                painter = painterResource(Res.drawable.check),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onBackground,
            )
        } else {
            Spacer(modifier = Modifier.size(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> MultiSelectDialog(
    modifier: Modifier = Modifier,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = MaterialTheme.colorScheme.background,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    icon: @Composable (() -> Unit)? = null,
    title: String? = null,
    properties: DialogProperties = DialogProperties(),
    /* key - visual */
    entries: Map<out T, String>,
    /* Selected keys used in entries */
    selectedKeys: Set<T>,
    confirmText: String? = null,
    dismissText: String? = null,
    dismiss: () -> Unit,
    confirm: (Set<T>) -> Unit,
    phoneTrailingIndicator: Boolean = false,
    iconProvider: (@Composable (key: T, value: String) -> Unit)? = null
) {
    val selected = remember {
        entries.keys
            .filter { selectedKeys.contains(it) }
            .toMutableStateList()
    }

    val selectedPainter = painterResource(Res.drawable.check)
    val (dismissFocus, confirmFocus) = remember { FocusRequester.createRefs() }

    AlertDialog(
        properties = properties,
        tonalElevation = tonalElevation,
        modifier = modifier.then(phoneCardBorder()),
        icon = icon,
        shape = if (LocalPhoneRoundedDesign.current) RoundedCornerShape(30.dp) else shape,
        iconContentColor = iconContentColor,
        containerColor = if (LocalPhoneRoundedDesign.current) LocalSettingsDialogSurface.current ?: LocalPhoneCardColor.current ?: containerColor else containerColor,
        onDismissRequest = {
            if (confirmText == null) {
                confirm(selected.toSet())
            } else {
                dismiss()
            }
        },
        title = title?.let { { Text(text = it) } },
        text = {
            LazyColumn(modifier = if (LocalPhoneRoundedDesign.current && LocalSettingsDialogSurface.current != null)
                Modifier.heightIn(max = 360.dp) else Modifier) {
                entries.forEach { (key, value) ->
                    item(key = key) {
                        val isSelected = selected.contains(key)
                        val toggle = {
                            if (isSelected) selected.remove(key) else selected.add(key)
                            Unit
                        }
                        if (phoneTrailingIndicator && LocalPhoneRoundedDesign.current) {
                            PhoneMultiSelectionItem(
                                text = value,
                                selected = isSelected,
                                onToggle = toggle,
                            )
                        } else {
                            SingleSelectionItem(
                                isSelected = isSelected,
                                key = key,
                                text = value,
                                iconProvider = iconProvider,
                                selectedPainter = selectedPainter,
                                modifier = Modifier.focusProperties {
                                    start = dismissFocus
                                    end = confirmFocus
                                },
                                onClick = toggle,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (LocalSettingsDialogSurface.current != null) LocalSettingsDialogWindow.current()
            if (confirmText != null) {
                WhiteButton(
                    onClick = {
                        confirm(selected.toSet())
                    },
                    text = confirmText,
                    modifier = Modifier.focusRequester(confirmFocus)
                )
            }
        },
        dismissButton = {
            if (dismissText != null) {
                if (LocalPhoneRoundedDesign.current && LocalSettingsDialogSurface.current != null) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = dismiss,
                        modifier = Modifier.focusRequester(dismissFocus),
                        shape = androidx.compose.foundation.shape.CircleShape,
                        border = androidx.compose.foundation.BorderStroke(1.dp, LocalPhoneCardStrokeColor.current ?: MaterialTheme.colorScheme.outlineVariant),
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground)
                    ) { Text(dismissText) }
                } else {
                    BlackButton(onClick = dismiss, text = dismissText, modifier = Modifier.focusRequester(dismissFocus))
                }
            }
        }
    )
}