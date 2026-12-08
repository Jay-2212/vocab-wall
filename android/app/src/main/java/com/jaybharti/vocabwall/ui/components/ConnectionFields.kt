package com.jaybharti.vocabwall.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.ui.ConnectionForm
import com.jaybharti.vocabwall.ui.TestStatus
import com.jaybharti.vocabwall.ui.isError
import com.jaybharti.vocabwall.ui.message
import com.jaybharti.vocabwall.ui.theme.VocabColors

/**
 * Worker URL + masked token fields, a Test button and friendly result text.
 * [extraAction] lets Home add a Save button next to Test.
 */
@Composable
fun ConnectionFields(
    form: ConnectionForm,
    modifier: Modifier = Modifier,
    extraAction: (@Composable () -> Unit)? = null,
) {
    ConnectionFields(
        url = form.url,
        token = form.token,
        tokenVisible = form.tokenVisible,
        status = form.status,
        onUrlChange = form::onUrlChange,
        onTokenChange = form::onTokenChange,
        onToggleTokenVisible = form::toggleTokenVisible,
        onTest = form::test,
        modifier = modifier,
        extraAction = extraAction,
    )
}

/** Stateless form of [ConnectionFields]; used by the form-backed overload and by UI screenshot tests. */
@Composable
internal fun ConnectionFields(
    url: String,
    token: String,
    tokenVisible: Boolean,
    status: TestStatus,
    onUrlChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onToggleTokenVisible: () -> Unit,
    onTest: () -> Unit,
    modifier: Modifier = Modifier,
    extraAction: (@Composable () -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        focusedBorderColor = MaterialTheme.colorScheme.onSurface,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedLabelColor = MaterialTheme.colorScheme.onSurface,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = VocabColors.White,
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = url,
            onValueChange = onUrlChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.ui_field_url)) },
            placeholder = {
                Text(
                    stringResource(R.string.ui_field_url_placeholder),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            colors = fieldColors,
            textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )

        OutlinedTextField(
            value = token,
            onValueChange = onTokenChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.ui_field_token)) },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            colors = fieldColors,
            textStyle = MaterialTheme.typography.bodyLarge,
            visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            trailingIcon = {
                IconButton(onClick = onToggleTokenVisible) {
                    Icon(
                        imageVector = if (tokenVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = stringResource(
                            if (tokenVisible) R.string.ui_hide_token else R.string.ui_show_token,
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SecondaryButton(
                onClick = {
                    focus.clearFocus()
                    onTest()
                },
                enabled = status != TestStatus.Running,
            ) {
                if (status == TestStatus.Running) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(stringResource(R.string.ui_test_connection))
            }
            extraAction?.invoke()
        }

        AnimatedVisibility(visible = status != TestStatus.Idle, enter = fadeIn(), exit = fadeOut()) {
            Text(
                text = status.message(context).orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = if (status.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
            )
        }
    }
}
