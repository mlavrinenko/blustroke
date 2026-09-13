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
import com.blustroke.app.ui.LocalBlustrokeColors

/**
 * Settings -> Profiles: one row per remote machine and an inline add/edit form.
 *
 * A profile names the language to recognize, the host keyboard layout to type
 * on, and the model to load; activating one reloads the recognizer, so the
 * switch is a deliberate tap and never happens on its own.
 */
@Composable
fun ProfilesSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val profiles = controller.profiles
    val book = profiles.book
    val models = controller.catalog
    val languages = controller.languages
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
                    summary = profileSummary(profile, models, languages),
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
                    onCancel = {
                        adding = false
                        editing = null
                    },
                    onSave = { name, layoutId, language, modelId ->
                        val error = editing
                            ?.let { profiles.update(it.id, name, layoutId, language, modelId) }
                            ?: profiles.add(name, layoutId, language, modelId)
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
 * One line for a row: language, layout and the model the profile resolves to,
 * so the list says what a switch would change without opening the editor.
 */
private fun profileSummary(
    profile: Profile,
    models: List<ModelEntry>,
    languages: LanguageCatalog,
): String {
    val language = profile.language?.let { languages.name(it) } ?: "Any language"
    val pinned = models.firstOrNull { it.id == profile.modelId }
    val model = when {
        pinned != null && (profile.language == null || pinned.languages.supports(profile.language)) ->
            pinned.name

        else -> {
            val covering = models.filter {
                profile.language == null || it.languages.supports(profile.language)
            }
            (covering.firstOrNull { it.isDefault } ?: covering.firstOrNull())?.name ?: "no model"
        }
    }
    return "$language · ${LayoutCatalog.name(profile.layoutId)} · $model"
}

/** The inline add/edit form; [onSave] returns a refusal or null when saved. */
@Composable
private fun ProfileEditor(
    initial: Profile?,
    seed: Profile,
    models: List<ModelEntry>,
    languages: LanguageCatalog,
    onCancel: () -> Unit,
    onSave: (name: String, layoutId: String, language: Language?, modelId: String?) -> ProfileError?,
) {
    val colors = LocalBlustrokeColors.current
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var layoutId by remember(initial) { mutableStateOf(initial?.layoutId ?: seed.layoutId) }
    var language by remember(initial) { mutableStateOf(initial?.language ?: seed.language) }
    var modelId by remember(initial) { mutableStateOf(initial?.modelId ?: seed.modelId) }
    var refusal by remember(initial) { mutableStateOf<ProfileError?>(null) }

    // Only languages some model recognizes can be chosen, so a profile never
    // points at a language the catalog cannot serve.
    val languageOptions = models.flatMap { it.languages.languages }.distinct()
    val modelOptions = models.filter { language == null || it.languages.supports(language!!) }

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

        Text("Language", color = colors.onSurfaceVariant, fontSize = 12.sp)
        ChipRow {
            FilterChip(
                selected = language == null,
                onClick = {
                    language = null
                    refusal = null
                },
                label = { Text("Any") },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            for (option in languageOptions) {
                FilterChip(
                    selected = language == option,
                    onClick = {
                        language = option
                        // Keep a pinned model only while it still covers the
                        // language; otherwise let resolution pick one.
                        val pinned = models.firstOrNull { it.id == modelId }
                        if (pinned != null && !pinned.languages.supports(option)) modelId = null
                        refusal = null
                    },
                    label = { Text(languages.name(option)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        Text("Host keyboard layout", color = colors.onSurfaceVariant, fontSize = 12.sp)
        ChipRow {
            for (choice in LayoutCatalog.builtIn) {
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
        if (modelOptions.isEmpty()) {
            Text("No model covers this language yet.", color = colors.error, fontSize = 12.sp)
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
                for (entry in modelOptions) {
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
        }

        refusal?.let { Text(it.description, color = colors.error, fontSize = 12.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { refusal = onSave(name, layoutId, language, modelId) },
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
