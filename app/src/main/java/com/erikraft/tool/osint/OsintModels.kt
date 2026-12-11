package com.erikraft.tool.osint

import kotlinx.serialization.Serializable

@Serializable
data class OsintResult(
    val id: String,
    val timestamp: Long,
    val category: String,
    val input: String,
    val output: String,
)

data class OsintCommand(
    val command: String,
    val label: String,
    val description: String,
    val category: String,
    val placeholder: String,
    val requiresInput: Boolean = true,
)

data class OsintField(
    val label: String,
    val value: String,
)

data class OsintResultCard(
    val title: String,
    val subtitle: String,
    val fields: List<OsintField>,
)