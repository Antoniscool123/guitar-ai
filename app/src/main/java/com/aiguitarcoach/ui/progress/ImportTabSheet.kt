package com.aiguitarcoach.ui.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.R
import com.aiguitarcoach.ui.components.PillVisual
import com.aiguitarcoach.ui.components.TonalPillButton
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.MonospaceTabTextStyle

/** Bottom sheet til import af ASCII-tab eller øvelses-JSON. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportTabSheet(
    onDismiss: () -> Unit,
    onImportTab: (text: String, title: String) -> Unit,
    onImportJson: (text: String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val spacing = GuitarTheme.spacing
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("tab") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = GuitarShapes.BottomSheet,
        containerColor = scheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.lg)
                .padding(bottom = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.progress_import),
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface
            )
            Text(
                text = "Indsæt ASCII-tab (e B G D A E) eller øvelses-JSON.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
            if (mode == "tab") {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Titel på øvelsen") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(if (mode == "tab") "Tab-tekst" else "JSON") },
                textStyle = if (mode == "tab") MonospaceTabTextStyle else MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().height(180.dp),
                maxLines = 12
            )
            TonalPillButton(
                text = if (mode == "tab") "Importér tab" else "Importér JSON",
                onClick = {
                    if (text.isNotBlank()) {
                        if (mode == "tab") onImportTab(text, title) else onImportJson(text)
                    }
                },
                enabled = text.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            )
            TonalPillButton(
                text = if (mode == "tab") "Skift til JSON-import" else "Skift til tab-import",
                onClick = { mode = if (mode == "tab") "json" else "tab" },
                visual = PillVisual.SECONDARY,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
