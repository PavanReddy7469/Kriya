package com.pavan.kriya.ui

import java.util.Calendar

data class UiStrings(
    val navHome: String,
    val navRoutines: String,
    val navSkills: String,
    val navMemory: String,
    val navSettings: String,
    val recentTitle: String,
    val runAgain: String,
    val typeCommandHint: String,
    val send: String,
    val setupAndStatus: String,
    val routinesTitle: String,
    val skillsTitle: String,
    val memoryTitle: String,
    val historyTitle: String,
    val settingsTitle: String,
    val emptyRoutines: String,
    val emptySkills: String,
    val emptyMemory: String,
    val emptyHistory: String
) {
    companion object {
        fun forLang(lang: String): UiStrings = if (lang == "te") TELUGU else ENGLISH

        fun greeting(lang: String, userName: String, hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): String {
            val firstName = userName.trim().split(Regex("""\s+""")).firstOrNull().orEmpty()
            val nameSuffix = if (firstName.isNotBlank()) ", $firstName" else ""
            return if (lang == "te") {
                val base = when (hourOfDay) {
                    in 5..11 -> "శుభోదయం"
                    in 12..16 -> "శుభ మధ్యాహ్నం"
                    in 17..20 -> "శుభ సాయంత్రం"
                    else -> "శుభ రాత్రి"
                }
                "$base$nameSuffix"
            } else {
                val base = when (hourOfDay) {
                    in 5..11 -> "Good morning"
                    in 12..16 -> "Good afternoon"
                    in 17..20 -> "Good evening"
                    else -> "Good night"
                }
                "$base$nameSuffix"
            }
        }

        val ENGLISH = UiStrings(
            navHome = "Home",
            navRoutines = "Routines",
            navSkills = "Skills",
            navMemory = "Memory",
            navSettings = "Settings",
            recentTitle = "Recent",
            runAgain = "Run again",
            typeCommandHint = "Ask Kriya anything…",
            send = "Send",
            setupAndStatus = "Setup & Status",
            routinesTitle = "Routines",
            skillsTitle = "Saved Skills",
            memoryTitle = "Personal Memory",
            historyTitle = "Task History",
            settingsTitle = "Settings",
            emptyRoutines = "No routines yet. Tap + to create a morning or bedtime routine.",
            emptySkills = "No saved skills yet. Run a task and Kriya learns it automatically.",
            emptyMemory = "Nothing remembered yet. Teach Kriya your favorite apps, playlists, or aliases.",
            emptyHistory = "No tasks run yet. Try a quick chip on the Home screen!"
        )

        val TELUGU = UiStrings(
            navHome = "హోమ్",
            navRoutines = "రొటీన్లు",
            navSkills = "స్కిల్స్",
            navMemory = "మెమరీ",
            navSettings = "సెట్టింగ్స్",
            recentTitle = "ఇటీవలి పనులు",
            runAgain = "మళ్ళీ నడుపు",
            typeCommandHint = "క్రియాను అడగండి…",
            send = "పంపు",
            setupAndStatus = "సెటప్ & స్థితి",
            routinesTitle = "రొటీన్లు",
            skillsTitle = "సేవ్ చేసిన స్కిల్స్",
            memoryTitle = "వ్యక్తిగత మెమరీ",
            historyTitle = "పనుల చరిత్ర",
            settingsTitle = "సెట్టింగ్స్",
            emptyRoutines = "ఇంకా రొటీన్లు లేవు. కొత్త రొటీన్ జోడించండి.",
            emptySkills = "ఇంకా స్కిల్స్ సేవ్ కాలేదు. ఒక పని నడిపితే క్రియా నేర్చుకుంటుంది.",
            emptyMemory = "ఇంకా ఏమీ సేవ్ చేయలేదు. మీ ఇష్టమైన యాప్ లేదా ప్లేలిస్ట్ చెప్పండి.",
            emptyHistory = "ఇంకా ఏ పనులు నడపలేదు. హోమ్ స్క్రీన్ నుండి ప్రారంభించండి!"
        )
    }
}
