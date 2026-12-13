package cardwise.designsystem.components

import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.icons.IconImage
import cardwise.designsystem.theme.CardwiseTheme
import org.jetbrains.compose.resources.stringResource
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.action_open_filter

/** Base input field. Used by [SearchField] and [CardwiseTextField]. */
@Composable
private fun FieldContainer(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    isError: Boolean = false,
    contentType: ContentType? = null,
) {
    val colors = CardwiseTheme.colors
    val shape = CardwiseTheme.shapes.lg
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = CardwiseTheme.typography.body.copy(color = colors.text),
        cursorBrush = SolidColor(colors.blue),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        modifier = if (contentType == null) modifier else modifier.semantics { this.contentType = contentType },
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .shadow(1.dp, shape, ambientColor = CardwiseTheme.colors.shadow, spotColor = CardwiseTheme.colors.shadow)
                    .background(colors.surface, shape)
                    .border(1.dp, if (isError) colors.danger else colors.line, shape)
                    .padding(start = 13.dp, end = if (trailing != null) 7.dp else 13.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading?.invoke()
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = CardwiseTheme.typography.body, color = colors.placeholder)
                    }
                    innerTextField()
                }
                trailing?.invoke()
            }
        },
    )
}

/** Search field with search icon and optional filter button. */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onFilterClick: (() -> Unit)? = null,
) {
    val colors = CardwiseTheme.colors
    FieldContainer(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        modifier = modifier,
        leading = { IconImage(CardwiseIcon.Search, tint = colors.muted, size = 18.dp) },
        trailing = onFilterClick?.let { onClick ->
            {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(colors.blueSoft)
                        .clickable(role = Role.Button, onClick = onClick),
                    contentAlignment = Alignment.Center,
                ) {
                    IconImage(CardwiseIcon.Sliders, tint = colors.blue, size = 18.dp, contentDescription = stringResource(Res.string.action_open_filter))
                }
            }
        },
    )
}

/**
 * Text field with label, e.g. for login, sign-up and profile.
 * Note: label spacing is not from Figma yet and still needs to be checked.
 *
 * @param isError shows a red border, e.g. when the backend rejected the value
 * @param contentType what the field holds, e.g. an email address, so the system can offer saved values
 * @param onDone called when the user presses "Done" on the keyboard
 */
@Composable
fun CardwiseTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    isPassword: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    isError: Boolean = false,
    contentType: ContentType? = null,
    onDone: (() -> Unit)? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = CardwiseTheme.typography.captionStrong, color = CardwiseTheme.colors.muted)
        FieldContainer(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            keyboardOptions = keyboardOptions,
            keyboardActions = if (onDone == null) {
                KeyboardActions.Default
            } else {
                KeyboardActions(onDone = {
                    onDone()
                    defaultKeyboardAction(ImeAction.Done)
                })
            },
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            isError = isError,
            contentType = contentType,
        )
    }
}

@Preview
@Composable
private fun InputsPreview() = PreviewContainer {
    SearchField("", onValueChange = {}, placeholder = "Name, Set oder Nummer", onFilterClick = {})
    SearchField("Auralith", onValueChange = {}, placeholder = "Name, Set oder Nummer")
    CardwiseTextField("alex@cardwise.app", onValueChange = {}, label = "E-Mail-Adresse")
    CardwiseTextField("", onValueChange = {}, label = "Passwort", placeholder = "Mindestens 6 Zeichen", isPassword = true)
    CardwiseTextField("alex@", onValueChange = {}, label = "E-Mail-Adresse (Fehler)", isError = true)
}
