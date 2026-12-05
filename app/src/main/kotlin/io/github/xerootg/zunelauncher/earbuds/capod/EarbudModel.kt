/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 * Rewritten and cut down for this project, 2026.
 */
package io.github.xerootg.zunelauncher.earbuds.capod

/**
 * The AirPods and Beats models these broadcasts name, by the two model bytes each broadcast
 * carries ([code]), with what each one has: two buds and a case, or one headset; whether it says
 * when it is worn; and which noise control modes it takes. [modelNumbers] are the numbers a set
 * gives for itself over a direct connection, which name the model before any broadcast is heard.
 */
enum class EarbudModel(
    val label: String,
    val code: Int,
    val form: Form,
    val earDetection: Boolean = false,
    val noise: Noise = Noise.None,
    val modelNumbers: Set<String> = emptySet(),
) {
    AirPods1("AirPods", 0x0220, Form.Buds, true, modelNumbers = setOf("A1523", "A1722")),
    AirPods2("AirPods (2nd gen)", 0x0F20, Form.Buds, true, modelNumbers = setOf("A2031", "A2032")),
    AirPods3("AirPods (3rd gen)", 0x1320, Form.Buds, true, modelNumbers = setOf("A2564", "A2565")),
    AirPods4("AirPods 4", 0x1920, Form.Buds, true, modelNumbers = setOf("A3050", "A3053", "A3054")),
    AirPods4Anc("AirPods 4 with noise cancelling", 0x1B20, Form.Buds, true, Noise.Adaptive, setOf("A3055", "A3056", "A3057")),
    AirPods5("AirPods 5", 0x3620, Form.Buds, true, Noise.Adaptive),
    AirPods5Wireless("AirPods 5 (wireless case)", 0x3020, Form.Buds, true, Noise.Adaptive),
    AirPodsPro("AirPods Pro", 0x0E20, Form.Buds, true, Noise.Basic, setOf("A2083", "A2084")),
    AirPodsPro2("AirPods Pro 2", 0x1420, Form.Buds, true, Noise.Adaptive, setOf("A2698", "A2699", "A2931")),
    AirPodsPro2Usbc("AirPods Pro 2 (USB-C)", 0x2420, Form.Buds, true, Noise.Adaptive, setOf("A3047", "A3048", "A3049")),
    AirPodsPro3("AirPods Pro 3", 0x2720, Form.Buds, true, Noise.Adaptive, setOf("A3063", "A3064", "A3065")),
    AirPodsMax("AirPods Max", 0x0A20, Form.Headset, true, Noise.Basic, setOf("A2096")),
    AirPodsMaxUsbc("AirPods Max (USB-C)", 0x1F20, Form.Headset, true, Noise.Basic, setOf("A3184")),
    AirPodsMax2("AirPods Max 2", 0x2D20, Form.Headset, true, Noise.Adaptive, setOf("A3454")),
    BeatsFlex("Beats Flex", 0x1020, Form.Headset, modelNumbers = setOf("A2295")),
    BeatsSolo3("Beats Solo 3", 0x0620, Form.Headset, modelNumbers = setOf("A1796")),
    BeatsSoloPro("Beats Solo Pro", 0x0C20, Form.Headset, noise = Noise.Basic, modelNumbers = setOf("A1881")),
    BeatsSolo4("Beats Solo 4", 0x2520, Form.Headset, modelNumbers = setOf("A3140")),
    BeatsSoloBuds("Beats Solo Buds", 0x2620, Form.Buds, modelNumbers = setOf("A3150", "A3151", "A3153")),
    // Known by its first model byte alone; the second varies.
    BeatsStudio3("Beats Studio 3", 0x0900, Form.Headset, noise = Noise.CancelOnly, modelNumbers = setOf("A1914")),
    BeatsStudioBuds("Beats Studio Buds", 0x1120, Form.Buds, noise = Noise.Basic, modelNumbers = setOf("A2512", "A2513", "A2514")),
    BeatsStudioBudsPlus("Beats Studio Buds +", 0x1620, Form.Buds, noise = Noise.Basic, modelNumbers = setOf("A2871", "A2872", "A2952")),
    BeatsStudioPro("Beats Studio Pro", 0x1720, Form.Headset, noise = Noise.Basic, modelNumbers = setOf("A2924")),
    Beats360("Beats 360", 0x3820, Form.Headset, noise = Noise.Basic, modelNumbers = setOf("A3577")),
    BeatsX("BeatsX", 0x0520, Form.Headset, modelNumbers = setOf("A1763")),
    Powerbeats3("Powerbeats 3", 0x0320, Form.Headset, modelNumbers = setOf("A1747")),
    Powerbeats4("Powerbeats 4", 0x0D20, Form.Headset, modelNumbers = setOf("A2015")),
    PowerbeatsPro("Powerbeats Pro", 0x0B20, Form.Buds, true, modelNumbers = setOf("A2047", "A2048", "A2453", "A2454")),
    PowerbeatsPro2("Powerbeats Pro 2", 0x1D20, Form.Buds, true, Noise.Basic, setOf("A3157", "A3158", "A3159")),
    BeatsFitPro("Beats Fit Pro", 0x1220, Form.Buds, true, Noise.Basic, setOf("A2576", "A2577", "A2578")),
    ;

    /** Two buds in a case, or a single headset (over-ear, or buds on one cable) with one battery. */
    enum class Form { Buds, Headset }

    /**
     * The noise control a model takes: none; off and noise cancelling only, without
     * transparency; off with noise cancelling and transparency; or those and adaptive.
     */
    enum class Noise { None, CancelOnly, Basic, Adaptive }

    companion object {
        /** The model whose broadcast carries these two model bytes, or null for one not known. */
        fun forCode(code: Int): EarbudModel? =
            entries.firstOrNull { it.code == code } ?: BeatsStudio3.takeIf { code shr 8 == BeatsStudio3.code shr 8 }

        /** The model a set names over a direct connection, or null for a number not known. */
        fun forModelNumber(number: String): EarbudModel? = number.trim().uppercase().let { n -> entries.firstOrNull { n in it.modelNumbers } }
    }
}
