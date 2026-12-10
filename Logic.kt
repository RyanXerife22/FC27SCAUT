package com.fc27.coach

data class Rec(val p: Player, val slot: String, val score: Double, val why: String)

object Logic {
    val formations = mapOf(
        "4-3-3" to listOf("GK", "LB", "CB", "CB", "RB", "CDM", "CM", "CM", "LW", "RW", "ST"),
        "4-4-2" to listOf("GK", "LB", "CB", "CB", "RB", "LM", "CM", "CM", "RM", "ST", "ST"),
        "4-2-3-1" to listOf("GK", "LB", "CB", "CB", "RB", "CDM", "CDM", "CAM", "LW", "RW", "ST"),
        "3-5-2" to listOf("GK", "CB", "CB", "CB", "LM", "CM", "CM", "CM", "RM", "ST", "ST"),
    )

    fun fits(p: Player, pos: String) = p.pos == pos || p.altPos.split(",", ";", " ", "/").any { it.trim() == pos }
    fun active(o: List<Player>) = o.filter { it.owned && !it.loaned }
    fun teamAvg(o: List<Player>): Int {
        val t = active(o).sortedByDescending { it.ovr }.take(11)
        return if (t.isEmpty()) 70 else t.map { it.ovr }.average().toInt()
    }

    /** Sinaliza jovens/jogadores: subir, emprestar ou vender. */
    fun flag(p: Player, o: List<Player>): String? {
        val avg = teamAvg(o)
        return when {
            p.loaned -> "Emprestado"
            p.youth && p.ovr >= avg - 4 -> "Subir ao time principal"
            p.youth && p.age >= 20 && p.ovr < avg - 12 -> "Emprestar por minutagem"
            p.age >= 23 && p.pot - p.ovr <= 1 && p.ovr < avg -> "Teto atingido: vender"
            else -> null
        }
    }

    private fun attrs(p: Player) = mapOf("Ritmo" to p.pac, "Finalização" to p.sho, "Passe" to p.pas, "Drible" to p.dri, "Defesa" to p.def, "Físico" to p.phy)
    private fun keys(pos: String) = when (pos) {
        "ST", "CF" -> listOf("Finalização", "Ritmo", "Drible")
        "LW", "RW", "LM", "RM" -> listOf("Ritmo", "Drible", "Passe")
        "CAM", "CM" -> listOf("Passe", "Drible", "Finalização")
        "CDM" -> listOf("Defesa", "Passe", "Físico")
        "CB" -> listOf("Defesa", "Físico", "Ritmo")
        "LB", "RB" -> listOf("Ritmo", "Defesa", "Passe")
        else -> emptyList()
    }

    fun plan(p: Player): String {
        val out = mutableListOf<String>()
        val ks = keys(p.pos)
        if (ks.isEmpty()) out += "Goleiro: priorize minutos de jogo e treino de goleiro."
        else {
            val a = attrs(p)
            val weak = ks.minByOrNull { a[it] ?: 99 }!!
            out += "Foco de treino: $weak (${a[weak]}), atributo-chave mais baixo para ${p.pos}."
        }
        if (p.pos == "CM" && p.def >= 70 && p.def >= p.pas) out += "Considere mudar para VOL (CDM): defesa forte."
        if (p.pos == "ST" && p.pas >= p.sho + 5 && p.dri >= 70) out += "Considere atuar como CAM/SA: passe acima da finalização."
        if (p.pos in listOf("LW", "RW") && p.def >= 65 && p.pac >= 70) out += "Perfil de ala/lateral ofensivo possível."
        if (p.age <= 21 && p.pot - p.ovr >= 8) out += "Alto potencial (+${p.pot - p.ovr}): garanta minutos, titular ou empréstimo com jogo."
        if (p.age >= 30) out += "Veterano: gerencie carga física e planeje a sucessão."
        if (p.skillMoves >= 4 && p.weakFoot <= 2) out += "Perna ruim limita o drible: treine perna fraca."
        return out.joinToString("\n")
    }

    fun slotsOf(formation: String) = (formations[formation] ?: formations.getValue("4-3-3"))

    fun depth(o: List<Player>, pos: String) = active(o).filter { fits(it, pos) }.sortedByDescending { it.ovr }

    fun alerts(c: Club, o: List<Player>): List<String> {
        val own = o.filter { it.owned }
        val out = mutableListOf<String>()
        own.filter { it.contract <= 1 }.forEach { out += "Contrato acabando: ${it.name} (${it.contract} ano(s))" }
        own.groupBy { it.pos }.filter { it.value.size > 3 && it.key != "CB" }
            .forEach { out += "Excesso na posição ${it.key}: ${it.value.size} jogadores" }
        val payroll = own.sumOf { it.wage }
        if (payroll > c.wageBudget) out += "Folha salarial estourada: $payroll / ${c.wageBudget}"
        if (c.budget < 0) out += "Orçamento de transferências negativo"
        if (own.isNotEmpty() && own.map { it.age }.average() > 28) out += "Média de idade alta (${"%.1f".format(own.map { it.age }.average())})"
        slotsOf(c.formation).distinct().forEach { pos ->
            val need = slotsOf(c.formation).count { it == pos }
            if (depth(own, pos).size < need + 1) out += "Sem reserva em $pos"
        }
        own.forEach { p -> flag(p, own)?.let { out += "${p.name}: $it" } }
        return out
    }

    fun recommend(c: Club, all: List<Player>): List<Rec> {
        val own = all.filter { it.owned }
        val market = all.filter { !it.owned }
        val avg = teamAvg(own)
        val recs = mutableListOf<Rec>()
        slotsOf(c.formation).distinct().forEach { pos ->
            val need = slotsOf(c.formation).count { it == pos }
            val have = depth(own, pos)
            val weakest = have.getOrNull(need - 1)?.ovr ?: (avg - 5)
            val reason = when {
                have.size < need + 1 -> "sem reserva em $pos"
                weakest < avg - 3 -> "setor $pos abaixo da média do time"
                else -> null
            } ?: return@forEach
            market.filter { fits(it, pos) && it.value <= c.budget && it.ovr >= weakest }
                .map {
                    var s = it.ovr * 0.5 + it.pot * 0.5
                    when (c.philosophy) {
                        "JOVENS" -> s -= maxOf(0, it.age - 23) * 2.0
                        "VETERANOS" -> s -= maxOf(0, 23 - it.age) * 1.0
                        else -> s -= maxOf(0, it.age - 28) * 1.0
                    }
                    if (it.contract <= 1) s += 3
                    Rec(it, pos, s, reason + (if (it.contract <= 1) "; contrato curto (barato)" else ""))
                }
                .sortedByDescending { it.score }.take(3).let { recs += it }
        }
        return recs.distinctBy { it.p.name }.sortedByDescending { it.score }.take(15)
    }
}

object OcrParser {
    private val posMap = mapOf("GOL" to "GK", "ZAG" to "CB", "LE" to "LB", "LD" to "RB", "VOL" to "CDM", "MC" to "CM",
        "MEI" to "CAM", "PE" to "LW", "PD" to "RW", "CA" to "ST", "MD" to "RM", "ME" to "LM")
    private val posRegex = Regex("\\b(GK|GOL|ZAG|CB|LE|LB|LD|RB|VOL|CDM|MC|CM|MEI|CAM|PE|LW|PD|RW|CA|ST|MD|RM|ME|LM)\\b")

    private fun money(t: String, vararg labels: String): Long? {
        for (l in labels) {
            val m = Regex("(?iu)$l\\D{0,6}([\\d.,]+)\\s*([MKmk])?").find(t) ?: continue
            val num = m.groupValues[1].replace(".", "").replace(",", ".").toDoubleOrNull() ?: continue
            val mult = when (m.groupValues[2].uppercase()) { "M" -> 1_000_000.0; "K" -> 1_000.0; else -> 1.0 }
            return (num * mult).toLong()
        }
        return null
    }

    /** Preenche o que for reconhecido; o usuário revisa tudo depois. */
    fun merge(base: Player, raw: String): Player {
        val t = raw.replace('\n', ' ')
        fun n(vararg k: String): Int? {
            for (key in k) Regex("(?iu)$key\\D{0,6}(\\d{2})").find(t)?.let { return it.groupValues[1].toInt() }
            return null
        }
        val name = raw.lines().map { it.trim() }.firstOrNull { l ->
            l.length >= 4 && l.count { it.isLetter() || it == ' ' } >= l.length * 0.9 && l.any { it == ' ' } && l == l.trim()
        }
        val pos = posRegex.find(raw.uppercase())?.value?.let { posMap[it] ?: it }
        return base.copy(
            name = name ?: base.name,
            age = n("IDADE", "AGE") ?: base.age,
            pos = pos ?: base.pos,
            ovr = n("GER", "OVR", "OVERALL", "GERAL") ?: base.ovr,
            pot = n("POT", "POTENCIAL", "POTENTIAL") ?: base.pot,
            pac = n("RIT", "PAC") ?: base.pac,
            sho = n("FIN", "SHO") ?: base.sho,
            pas = n("PAS") ?: base.pas,
            dri = n("DRI") ?: base.dri,
            def = n("DEF") ?: base.def,
            phy = n("FÍS", "FIS", "PHY") ?: base.phy,
            foot = if (Regex("(?iu)(esquerd|left)").containsMatchIn(t)) "E" else if (Regex("(?iu)(direit|right)").containsMatchIn(t)) "D" else base.foot,
            skillMoves = Regex("(?iu)(fintas|skill)\\D{0,6}([1-5])").find(t)?.groupValues?.get(2)?.toInt() ?: base.skillMoves,
            weakFoot = Regex("(?iu)(perna ruim|weak foot)\\D{0,6}([1-5])").find(t)?.groupValues?.get(2)?.toInt() ?: base.weakFoot,
            value = money(t, "VALOR", "VALUE") ?: base.value,
            wage = money(t, "SALÁRIO", "SALARIO", "WAGE") ?: base.wage,
            contract = Regex("(?iu)(contrato|contract)\\D{0,10}(20)?(\\d{2})").find(t)?.let {
                val y = 2000 + it.groupValues[3].toInt(); (y - 2026).coerceIn(0, 6)
            } ?: base.contract,
        )
    }
}app/src/main/java/com/fc27/coach/Logic.kt
