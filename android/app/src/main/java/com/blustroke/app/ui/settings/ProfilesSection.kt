package com.blustroke.app.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.Language
import com.blustroke.app.LanguageCatalog
import com.blustroke.app.LayoutCatalog
import com.blustroke.app.ModelEntry
import com.blustroke.app.Profile
import com.blustroke.app.ProfileError
import com.blustroke.app.profileDraft
import com.blustroke.app.profileModelNote
import com.blustroke.app.resolveProfileModel
import com.blustroke.app.ui.LocalBlustrokeColors

/**
 * Settings -> Profiles: one row per remote machine and an inline add/edit form.
 *
 * A profile names the languages to recognize (in preference order), the host
 * keyboard layout to type on, and the model to load; activating one reloads the
 * recognizer, so the switch is a deliberate tap and never happens on its own.
 */
@Composable
fun ProfilesSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val profiles = controller.profiles
    val book = profiles.book
    val models = controller.catalog
    val languages = controller.languages
    val layouts = controller.layouts
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Profile?>(null) }
    var refusal by remember { mutableStateOf<ProfileError?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Profiles", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Each profile is one computer: what to recognize and the layout its keyboard uses.",
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )
            Text(
                "The dongle cannot see which computer it is plugged into, so pick the profile yourself.",
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )

            if (book.profiles.isEmpty()) {
                Text(
                    "No profiles yet. Dictation uses the model chosen on the Models screen " +
                        "and the US keyboard layout until you add one.",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            for (profile in book.profiles) {
                ProfileRow(
                    profile = profile,
                    active = profile.id == book.active?.id,
                    summary = profileSummary(profile, models, languages, layouts),
                    lastProfile = book.profiles.size <= 1,
                    onActivate = {
                        refusal = null
                        profiles.activate(profile.id)
                    },
                    onEdit = {
                        adding = false
                        refusal = null
                        editing = profile
                    },
                    onDuplicate = { profiles.duplicate(profile.id) },
                    onDelete = { refusal = profiles.remove(profile.id) },
                )
            }
            refusal?.let { Text(it.description, color = colors.error, fontSize = 12.sp) }

            if (adding || editing != null) {
                ProfileEditor(
                    initial = editing,
                    seed = profileDraft(controller.active?.id),
                    models = models,
                    languages = languages,
                    layouts = layouts,
                    onCancel = {
                        adding = false
                        editing = null
                    },
                    onSave = { name, layoutId, chosen, modelId ->
                        val error =
                            editing
                                ?.let { profiles.update(it.id, name, layoutId, chosen, modelId) }
                                ?: profiles.add(name, layoutId, chosen, modelId)
                        if (error == null) {
                            adding = false
                            editing = null
                        }
                        error
                    },
                )
            } else {
                Button(
                    onClick = { adding = true },
                    modifier = Modifier.heightIn(min = 48.dp).padding(top = 6.dp),
                ) {
                    Text("Add profile")
                }
            }
        }
    }
}

/** One profile: name and summary, then use, edit, copy and delete. */
@Composable
private fun ProfileRow(
    profile: Profile,
    active: Boolean,
    summary: String,
    lastProfile: Boolean,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(profile.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(summary, color = colors.onSurfaceVariant, fontSize = 12.sp)
            }
            if (active) {
                Text("active", color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!active) {
                TextButton(onClick = onActivate, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Use")
                }
            }
            TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Edit")
            }
            TextButton(onClick = onDuplicate, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Copy")
            }
            if (!lastProfile) {
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Delete", color = colors.error)
                }
            }
        }
    }
}

/**
 * One line for a row: languages, layout and the model the profile resolves to,
 * so the list says what a switch would change without opening the editor.
 */
private fun profileSummary(
    profile: Profile,
    models: List<ModelEntry>,
    languages: LanguageCatalog,
    layouts: LayoutCatalog,
): String {
    val listed =
        if (profile.languages.isEmpty()) {
            "Any language"
        } else {
            languages.label(profile.languages)
        }
    val model = if (models.isEmpty()) "no model" else resolveProfileModel(profile, models).name
    return "$listed · ${layouts.name(profile.layoutId)} · $model"
}

/** The inline add/edit form; [onSave] returns a refusal or null when saved. */
@Composable
private fun ProfileEditor(
    initial: Profile?,
    seed: Profile,
    models: List<ModelEntry>,
    languages: LanguageCatalog,
    layouts: LayoutCatalog,
    onCancel: () -> Unit,
    onSave: (name: String, layoutId: String, languages: List<Language>, modelId: String?) -> ProfileError?,
) {
    val colors = LocalBlustrokeColors.current
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var layoutId by remember(initial) { mutableStateOf(initial?.layoutId ?: seed.layoutId) }
    var chosen by remember(initial) { mutableStateOf(initial?.languages ?: seed.languages) }
    var modelId by remember(initial) { mutableStateOf(initial?.modelId ?: seed.modelId) }
    var refusal by remember(initial) { mutableStateOf<ProfileError?>(null) }

    // Only languages some model recognizes can be chosen, so a profile never
    // points at a language the catalog cannot serve.
    val languageOptions = models.flatMap { it.languages.languages }.distinct()
    // A pin must cover every listed language; a partial entry is what Auto is
    // for, and the note under the picker says what the resolved one misses.
    val pinnedOptions =
        models.filter { entry ->
            chosen.isEmpty() || chosen.all { entry.languages.supports(it) }
        }
    val draft = Profile("", name, layoutId, chosen, modelId)

    /** Replaces the list, dropping a pin the wider list outgrows. */
    fun choose(next: List<Language>) {
        chosen = next
        val pinned = models.firstOrNull { it.id == modelId }
        if (pinned != null && next.any { !pinned.languages.supports(it) }) modelId = null
        refusal = null
    }

    /** Moves one language one step; the buttons disable at the ends. */
    fun move(
        index: Int,
        delta: Int,
    ) {
        val next = chosen.toMutableList()
        val moved = next.removeAt(index)
        next.add((index + delta).coerceIn(0, next.size), moved)
        choose(next)
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                refusal = null
            },
            label = { Text("Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text("Languages", color = colors.onSurfaceVariant, fontSize = 12.sp)
        Text(
            "In preference order: dictation recognizes the first, the rest are " +
                "what a model should switch to when it can.",
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        if (chosen.isEmpty()) {
            Text("Any language.", color = colors.onSurface, fontSize = 13.sp)
        }
        chosen.forEachIndexed { index, option ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    languages.name(option),
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = index > 0,
                    onClick = { move(index, -1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Up")
                }
                TextButton(
                    enabled = index < chosen.lastIndex,
                    onClick = { move(index, 1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Down")
                }
                TextButton(
                    onClick = { choose(chosen.filterNot { it == option }) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Remove", color = colors.error)
                }
            }
        }
        val addable = languageOptions.filterNot { it in chosen }
        if (chosen.isNotEmpty() || addable.isNotEmpty()) {
            ChipRow {
                if (chosen.isNotEmpty()) {
                    FilterChip(
                        selected = false,
                        onClick = { choose(emptyList()) },
                        label = { Text("Any") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
                for (option in addable) {
                    FilterChip(
                        selected = false,
                        onClick = { choose(chosen + option) },
                        label = { Text(languages.name(option)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
        }

        Text("Host keyboard layout", color = colors.onSurfaceVariant, fontSize = 12.sp)
        ChipRow {
            for (choice in layouts.builtIn) {
                FilterChip(
                    selected = layoutId == choice.id,
                    onClick = {
                        layoutId = choice.id
                        refusal = null
                    },
                    label = { Text(choice.name) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        Text("Model", color = colors.onSurfaceVariant, fontSize = 12.sp)
        if (models.isEmpty()) {
            Text("No models in the catalog yet.", color = colors.error, fontSize = 12.sp)
        } else {
            ChipRow {
                FilterChip(
                    selected = modelId == null,
                    onClick = {
                        modelId = null
                        refusal = null
                    },
                    label = { Text("Auto") },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                for (entry in pinnedOptions) {
                    FilterChip(
                        selected = modelId == entry.id,
                        onClick = {
                            modelId = entry.id
                            refusal = null
                        },
                        label = { Text(entry.name) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            profileModelNote(draft, resolveProfileModel(draft, models), languages)?.let {
                Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp)
            }
        }

        refusal?.let { Text(it.description, color = colors.error, fontSize = 12.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { refusal = onSave(name, layoutId, chosen, modelId) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(if (initial == null) "Add" else "Save")
            }
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        }
        Text(
            "Switching to a profile reloads the model; dictation stops while it starts.",
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
    }
}

/** A single scrollable line of chips, so a long list never wraps oddly. */
@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}
