package com.flowzx.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitPill
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.theme.LocalConduitColors

@Composable
fun RulesScreen(repository: FlowzxRepository) {
    val c = LocalConduitColors.current
    val rules by repository.rules.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("分流规则", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text("${rules.count { it.enabled }} / ${rules.size} 条已启用", fontSize = 12.sp, color = c.fgFaint)
            }
            Button(
                onClick = { showAddDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = c.flow, contentColor = Color.White)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text("新增规则", fontSize = 12.sp)
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(rules, key = { it.id }) { rule ->
                ConduitCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = rule.value,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                                color = c.fg
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ConduitPill(rule.type, c.surface3, c.fgDim)
                                val (bg, fg) = when (rule.action) {
                                    "proxy" -> c.flowWeak to c.flowHi
                                    "direct" -> c.okWeak to c.ok
                                    else -> c.errWeak to c.err
                                }
                                ConduitPill(rule.action.uppercase(), bg, fg)
                            }
                        }
                        Switch(
                            checked = rule.enabled,
                            onCheckedChange = { repository.toggleRule(rule.id) }
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var value by remember { mutableStateOf("") }
        var action by remember { mutableStateOf("proxy") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("新增域名规则") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text("域名后缀（如 google.com）") },
                        singleLine = true
                    )
                    ConduitSegmentedControl(
                        items = listOf("proxy", "direct", "reject"),
                        selected = action,
                        labelOf = { it.uppercase() },
                        onSelect = { action = it }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (value.isNotBlank()) {
                        repository.addRule("domain_suffix", value, action)
                        showAddDialog = false
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("取消") }
            }
        )
    }
}
