package com.bratai.assistant.scenario

import com.bratai.assistant.action.Action

// Один шаг сценария: действие и флаг «спросить подтверждение»
// (для действий без возможности отмены).
data class ScenarioStep(
    val rawText: String,
    val action: Action,
    val requiresConfirmation: Boolean = false
)
