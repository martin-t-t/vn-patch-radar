package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.martintt.vnpatchradar.core.settings.Settings

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(
    settings: Settings,
    onChange: ((Settings) -> Settings) -> Unit,
    openLink: (String) -> Unit,
    gameNative: GameNativeSetup?,
    secondScreen: SecondScreenState,
    updates: UpdateModel?,
    updateCheck: UpdateCheck?,
) = Column(
    verticalArrangement = Arrangement.spacedBy(12.dp),
    modifier =
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = margin, vertical = 20.dp)
            .widthIn(max = 860.dp),
) {
    Heading("Which patches to show")
    Option(
        "Restoration / 18+ patches",
        "Restores content cut from the store version. Also shows suggestive and adult covers. " +
            "Translations with adult content are always listed, with an 18+ label.",
        settings.showAdult,
    ) { on -> onChange { it.copy(showAdult = on) } }
    Option(
        "Machine translations",
        "Always labelled as machine translated.",
        settings.showMachineTranslations,
    ) { on -> onChange { it.copy(showMachineTranslations = on) } }

    Heading("Your languages", Modifier.padding(top = 14.dp))
    Text("Patches in these languages come first.", style = Type.body, color = Palette.muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LANGUAGES.forEach { (code, name) ->
            LanguageChip(name, code in settings.languages) { on ->
                onChange { it.copy(languages = if (on) it.languages + code else it.languages - code) }
            }
        }
    }

    if (secondScreen != SecondScreenState.NONE) {
        Heading("Screens", Modifier.padding(top = 14.dp))
        Option(
            "Use both screens",
            "Shows the patches of the selected game on the other screen.",
            settings.useSecondScreen,
        ) { on -> onChange { it.copy(useSecondScreen = on) } }
    }

    gameNative?.let {
        Heading("Where games come from", Modifier.padding(top = 14.dp))
        Text("The folder that you chose in GameNative under Frontend Sync.", style = Type.body, color = Palette.muted)
        ActionButton("Choose another folder", it.chooseFolder)
    }

    updates?.let {
        Heading("Version ${it.version}", Modifier.padding(top = 14.dp))
        Text(
            when (updateCheck) {
                UpdateCheck.CHECKING -> "Looking for a newer version."
                UpdateCheck.NEWEST -> "This is the newest version."
                UpdateCheck.FAILED -> "GitHub did not answer. Try again later."
                null -> "The app asks GitHub for a newer version when it starts."
            },
            style = Type.body,
            color = Palette.muted,
        )
        ActionButton("Check for updates", { it.check(asked = true) })
    }

    Heading("About", Modifier.padding(top = 14.dp))
    Text(
        "Games, patches and covers come from VNDB, the visual novel database, and are used under its data licence. " +
            "Patches are made by others. This app only links to them, and guesses their type and edition from what VNDB says.",
        style = Type.body,
        color = Palette.muted,
    )
    Text(
        "To look games up, the app sends their store IDs to VNDB, and to Steam for its artwork. It never sends your " +
            "account or your other files.",
        style = Type.body,
        color = Palette.muted,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton("VNDB", { openLink("https://vndb.org") })
        ActionButton("VNDB data licence", { openLink("https://vndb.org/d17#4") })
    }
}

@Composable
private fun Option(
    title: String,
    text: String,
    on: Boolean,
    onChange: (Boolean) -> Unit,
) = Row(
    horizontalArrangement = Arrangement.spacedBy(20.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier =
        Modifier
            .fillMaxWidth()
            .clip(CornerShape)
            .background(Palette.surface)
            .focusRing()
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .padding(18.dp),
) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = Type.strong, color = Palette.text)
        Text(text, style = Type.body, color = Palette.muted)
    }
    Switch(checked = on, onCheckedChange = null)
}

@Composable
private fun LanguageChip(
    name: String,
    on: Boolean,
    onChange: (Boolean) -> Unit,
) = Text(
    name,
    style = Type.strong,
    color = if (on) Palette.background else Palette.text,
    modifier =
        Modifier
            .heightIn(min = 44.dp)
            .clip(PillShape)
            .background(if (on) Palette.text else Palette.surface)
            .border(1.dp, Palette.line, PillShape)
            .focusRing(PillShape)
            .toggleable(on, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 10.dp),
)
