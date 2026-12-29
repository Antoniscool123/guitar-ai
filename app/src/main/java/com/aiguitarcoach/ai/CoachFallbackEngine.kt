package com.aiguitarcoach.ai

import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.CoachPayload
import com.aiguitarcoach.data.PracticeSession

/**
 * Regel-baseret dansk feedback — virker fra første installering uden model.
 * Afleder KUN råd fraSession-metrikker (ingen hallucinering).
 * Kan også bruges som fallback når LLM'en fejler eller ikke er indlæst.
 */
class CoachFallbackEngine {

    fun respond(
        userText: String,
        payload: CoachPayload?,
        recentSessions: List<PracticeSession>,
        language: CoachLanguage = CoachLanguage.DANSK
    ): String {
        val tips = mutableListOf<String>()
        val p = payload

        if (p != null) {
            // Nøjagtighed
            when {
                p.accuracyPct >= 90 -> tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "Excellent accuracy at ${p.accuracyPct.toInt()}% — you can raise the tempo slightly."
                    else "Flot præcision på ${p.accuracyPct.toInt()}% i ${p.exercise}. Du kan roligt skrue et par BPM op."
                )
                p.accuracyPct >= 70 -> tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "Solid run at ${p.accuracyPct.toInt()}%. Repeat it at the same tempo until it is clean."
                    else "Solid gennemspilning på ${p.accuracyPct.toInt()}%. Gentag ved samme tempo, til det sidder rent."
                )
                p.accuracyPct > 0 -> tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "Accuracy is ${p.accuracyPct.toInt()}% — lower the tempo 10% and rebuild."
                    else "Nøjagtigheden er ${p.accuracyPct.toInt()}%. Sænk tempoet ca. 10% og byg det op igen stille og roligt."
                )
            }
            // BPM-afstand
            if (p.targetBpm > p.achievedBpm && p.accuracyPct >= 80) {
                tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "You reached ${p.achievedBpm} of ${p.targetBpm} BPM. Next session: +5 BPM."
                    else "Du nåede ${p.achievedBpm} af ${p.targetBpm} BPM. Næste pas: +5 BPM."
                )
            }
            // Timing-bias
            when (p.timingBias) {
                "tidlig" -> tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "You tend to play early. Count one beat ahead and let the metronome lead."
                    else "Du har tendens til at spille tidligt. Tæl ét slag frem og lad metronomen føre."
                )
                "sen" -> tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "You tend to play late. Aim slightly ahead of the click and use shorter motions."
                    else "Du har tendens til at spille sent. Sigt lidt foran klikket og brug kortere bevægelser."
                )
            }
            // Svag overgang
            p.weakTransitions.firstOrNull()?.let { w ->
                tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "Weak spot: string ${w.fromString} fret ${w.fromFret} → string ${w.toString} fret ${w.toFret}. Loop just those two notes slowly."
                    else "Svagt punkt: streng ${w.fromString} bånd ${w.fromFret} → streng ${w.toString} bånd ${w.toFret}. Loop kun de to toner langsomt."
                )
            }
            // Pitch
            if (p.pitchNote.isNotBlank() && p.pitchNote != "—") {
                tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "Last detected note: ${p.pitchNote}. Check that fret with the tuner if it buzzes."
                    else "Sidst hørt tone: ${p.pitchNote}. Tjek båndet i tuneren, hvis den buzzer."
                )
            }
        } else {
            // Ingen sessiondata: generelt, ærligt råd baseret på brugerens tekst.
            val lower = userText.lowercase()
            when {
                "power" in lower -> tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "For clean power chords: keep fingers 1-3-4 tight, mute the thin strings with your ring finger and use a light touch."
                    else "For rene power chords: hold 1-3-4 fingrene kompakt, dæmp de tynde strenge med ringfingeren og spil let."
                )
                "buzz" in lower || "sum" in lower -> tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "Buzzing is usually too little finger pressure or too close to the fret edge — press just behind the fret."
                    else "Buzz skyldes typisk for let fingertryk eller for langt fra båndet — tryk lige bag båndkanten."
                )
                "warm" in lower || "opvarm" in lower -> tips.add(
                    if (language == CoachLanguage.ENGLISH)
                        "Warm-up idea: 2 min chromatic spider, 3 min chord changes, 3 min slow pentatonic, 2 min metronome grooves."
                    else "Opvarmning: 2 min kromatisk spider, 3 min akkordskift, 3 min langsom pentatonisk, 2 min metronom-groove."
                )
                else -> {
                    if (recentSessions.isNotEmpty()) {
                        val last = recentSessions.first()
                        tips.add(
                            if (language == CoachLanguage.ENGLISH)
                                "Last session: ${last.exerciseTitle} at ${last.achievedBpm} BPM with ${last.accuracyPct.toInt()}% accuracy. Repeat it today +5 BPM."
                            else "Sidste pas: ${last.exerciseTitle} ved ${last.achievedBpm} BPM med ${last.accuracyPct.toInt()}% nøjagtighed. Gentag i dag ved +5 BPM."
                        )
                    } else {
                        tips.add(
                            if (language == CoachLanguage.ENGLISH)
                                "No sessions yet — start \"Power Chord Fundament\" at 70 BPM. Short and clean beats long and messy."
                            else "Ingen sessioner endnu — start med \"Power Chord Fundament\" ved 70 BPM. Kort og rent slår langt og rodet."
                        )
                    }
                }
            }
        }

        val header = if (language == CoachLanguage.ENGLISH) "Coach (basis-mode)" else "Coach (basis-mode)"
        return (listOf(header) + tips.take(4).mapIndexed { i, t -> "${i + 1}. $t" })
            .joinToString("\n")
    }
}
