package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Size
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import io.github.martintt.vnpatchradar.core.Cover

/** The cover, or the title when there is none or it may not be shown. */
@Composable
internal fun CoverImage(
    title: String,
    cover: Cover?,
    showAdult: Boolean,
    modifier: Modifier = Modifier,
) = Box(modifier.clip(CoverShape).background(Palette.panel), contentAlignment = Alignment.Center) {
    Text(
        title,
        style = Type.label,
        color = Palette.muted,
        textAlign = TextAlign.Center,
        overflow = TextOverflow.Ellipsis,
        maxLines = 5,
        modifier = Modifier.padding(8.dp),
    )
    if (cover != null && (cover.safe || showAdult)) {
        AsyncImage(
            // Scaled down while it is read, a cover would look grainy.
            model =
                ImageRequest
                    .Builder(LocalPlatformContext.current)
                    .data(cover.url)
                    .size(Size.ORIGINAL)
                    .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Medium,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * @param main for the one thing that most people want to do here.
 * @param overArt whether there may be bright artwork behind it.
 */
@Composable
internal fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    main: Boolean = false,
    overArt: Boolean = false,
) = Box(
    contentAlignment = Alignment.Center,
    modifier =
        modifier
            .heightIn(min = 48.dp)
            .clip(PillShape)
            .background(
                when {
                    main && enabled -> Palette.text
                    overArt -> Palette.shade
                    else -> Palette.raised
                },
            ).focusRing(PillShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 12.dp),
) {
    val shown =
        when {
            !enabled -> Palette.muted
            main -> Palette.background
            else -> Palette.text
        }
    Text(text, style = Type.strong, color = shown, textAlign = TextAlign.Center)
}

/** A round button over the artwork. The [description] says what it does. */
@Composable
internal fun IconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) = Box(
    contentAlignment = Alignment.Center,
    modifier =
        modifier
            .size(48.dp)
            .clip(PillShape)
            .background(Palette.shade)
            .focusRing(PillShape)
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
) { Icon(icon, contentDescription = null, tint = if (enabled) Palette.text else Palette.muted) }

/** Says that the game has a patch, or what else is known about it. */
@Composable
internal fun PatchStatus(
    text: String,
    isInstalled: Boolean,
    color: Color,
    style: TextStyle,
) = Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
    if (isInstalled) Icon(Icons.check, contentDescription = null, tint = Palette.text, modifier = Modifier.size(18.dp))
    Text(
        text,
        style = style,
        color = if (isInstalled) Palette.text else color,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** @param onSearch called for the Enter key and the search button of a touch keyboard. */
@Composable
internal fun SearchField(
    text: String,
    onChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit = {},
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        singleLine = true,
        shape = PillShape,
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Palette.shade,
                unfocusedContainerColor = Palette.shade,
            ),
        textStyle = Type.body,
        placeholder = { Text(placeholder, style = Type.body, color = Palette.muted) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier =
            Modifier
                .widthIn(max = 280.dp)
                .focusRing(PillShape)
                // Otherwise the text field keeps these keys, and the focus with them.
                .onPreviewKeyEvent { event ->
                    val direction = event.key.direction.takeIf { it == FocusDirection.Up || it == FocusDirection.Down }
                    direction != null && event.type == KeyEventType.KeyDown && focus.moveFocus(direction)
                },
    )
}

@Composable
internal fun Label(
    text: String,
    color: Color,
    filled: Boolean = false,
) = Text(
    text,
    style = Type.label,
    color = if (filled) Palette.background else color,
    modifier =
        Modifier
            .then(if (filled) Modifier.background(color, CornerShape) else Modifier.border(1.dp, color, CornerShape))
            .padding(horizontal = 9.dp, vertical = 3.dp),
)

@Composable
internal fun Heading(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Palette.text,
) = Text(text, style = Type.heading, color = color, modifier = modifier.semantics { heading() })

/** Something the user should know about, without stopping them. */
@Composable
internal fun Notice(text: String) =
    Text(
        text,
        style = Type.body,
        color = Palette.text,
        modifier = Modifier.fillMaxWidth().background(Palette.shade, CornerShape).padding(14.dp),
    )

@Composable
internal fun EmptyMessage(
    title: String,
    text: String,
) = Column(
    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = Modifier.fillMaxSize().padding(24.dp),
) {
    Heading(title)
    Text(
        text,
        style = Type.body,
        color = Palette.muted,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 460.dp),
    )
}

/** Lets the user open [url] on a phone, for when this device has no convenient browser. */
@Composable
internal fun QrDialog(
    url: String,
    message: String?,
    onClose: () -> Unit,
) = Dialog(onDismissRequest = onClose) { QrCard(url, message, onClose) }

@Composable
internal fun QrCard(
    url: String,
    message: String?,
    onClose: () -> Unit,
) {
    val close = remember { FocusRequester() }
    LaunchedEffect(Unit) { close.requestFocus() }
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.widthIn(max = 420.dp).background(Palette.panel, CornerShape).padding(24.dp),
    ) {
        Heading("Open on your phone")
        message?.let { Text(it, style = Type.body, color = Palette.text, textAlign = TextAlign.Center) }
        Image(
            rememberQrCodePainter(url),
            contentDescription = "QR code for $url",
            modifier = Modifier.background(Color.White, CornerShape).padding(16.dp).size(220.dp),
        )
        Text(url, style = Type.label, color = Palette.muted, textAlign = TextAlign.Center)
        ActionButton("Close", onClose, Modifier.focusRequester(close))
    }
}

@Composable
internal fun HintBar(hints: List<Hint>) =
    Row(
        horizontalArrangement = Arrangement.spacedBy(26.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().background(Palette.shade).padding(horizontal = margin, vertical = 8.dp),
    ) {
        hints.forEach { hint ->
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(hint.button, Palette.text, filled = true)
                Text(hint.action, style = Type.body, color = Palette.text)
            }
        }
    }
