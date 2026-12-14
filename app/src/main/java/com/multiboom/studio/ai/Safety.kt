package com.multiboom.studio.ai

/**
 * Базовая локальная проверка детского контента и оригинальности.
 * Это не замена ручной проверки: она ловит явные проблемы и предупреждает пользователя.
 */
object SafetyFilter {
    private val unsafe = listOf(
        "убий", "убит", "кров", "оружи", "пистолет", "автомат", "нож в", "застрел", "смерт", "труп", "наркот", "алкогол",
        "водк", "пиво", "сигарет", "курит", "секс", "голый", "голая", "эротик", "суицид", "самоубий", "насили", "пытк",
        "ужас", "кошмар", "зомби", "расчлен", "казн", "террор", "бомб", "взорвал",
        "kill", "blood", "gun", "weapon", "dead body", "drug", "alcohol", "beer", "cigarette", "sex", "nude", "suicide",
        "torture", "gore", "zombie", "terror", "bomb",
    )
    private val unsafeWords = listOf("дурак", "идиот", "тупой", "stupid", "idiot", "shut up", "заткнись")

    /** Известные защищённые персонажи и франшизы — их нельзя копировать. */
    private val protectedIp = listOf(
        "маша и медведь", "смешарики", "крош", "нюша", "фиксики", "нолик", "симка", "лунтик", "барбоскины",
        "три кота", "синий трактор", "чебурашка", "винни-пух", "винни пух", "простоквашино", "ну, погоди", "ну погоди",
        "микки", "минни маус", "дональд дак", "peppa", "пеппа", "свинка пеппа", "paw patrol", "щенячий патруль",
        "пикачу", "pikachu", "покемон", "pokemon", "соник", "sonic", "марио", "mario", "эльза", "elsa", "холодное сердце",
        "frozen", "человек-паук", "spider-man", "spiderman", "бэтмен", "batman", "губка боб", "spongebob", "фиксик",
        "cocomelon", "bluey", "блуи", "тачки", "молния маккуин", "миньон", "minion", "шрек", "shrek", "гарри поттер",
        "harry potter", "дисней", "disney", "pixar", "пиксар", "baby shark", "малыш акулёнок", "хелло китти", "hello kitty",
    )

    data class Report(val unsafe: List<String>, val rude: List<String>, val protected: List<String>) {
        val ok get() = unsafe.isEmpty() && protected.isEmpty()
        val hasWarnings get() = !ok || rude.isNotEmpty()
        fun describe(): String = buildList {
            if (unsafe.isNotEmpty()) add("Неподходящие для детей темы: ${unsafe.joinToString()}")
            if (rude.isNotEmpty()) add("Грубые слова: ${rude.joinToString()}")
            if (protected.isNotEmpty()) add("Похоже на чужих защищённых персонажей: ${protected.joinToString()}")
        }.joinToString("\n")
    }

    fun check(text: String): Report {
        val t = text.lowercase()
        return Report(
            unsafe = unsafe.filter { t.contains(it) }.distinct(),
            rude = unsafeWords.filter { t.contains(it) }.distinct(),
            protected = protectedIp.filter { t.contains(it) }.distinct(),
        )
    }

    const val SYSTEM_RULES = """
Ты — сценарист оригинальных детских мультфильмов. Строгие правила:
- Контент только для детей: без насилия, крови, оружия, страшных сцен, грубости, взрослых тем, опасного поведения, которое ребёнок может повторить.
- Только оригинальные персонажи и миры. Никогда не используй и не копируй чужих персонажей, франшизы, песни, тексты и узнаваемые сюжеты.
- Конфликты мягкие, решаются дружбой, смекалкой, добротой. Финал позитивный.
- Реплики короткие (до 15 слов), понятные детям, без сленга.
- Не упоминай реальных людей, бренды и рекламу.
"""
}
