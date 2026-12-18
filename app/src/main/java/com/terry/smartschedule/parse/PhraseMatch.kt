package com.terry.smartschedule.parse

/**
 * 否定词判断 / 取消词的统一识别。
 *
 * 之前 `Revise.RE_CANCEL` 只用单字符后顾 `(?<![不没别])`：
 * - 「不能取消报名」里的「取消」前面是「能」，被当成真的取消；
 * - 「没有取消」同理；
 * - 「不用改到后天」里的「改到」也不是改期。
 *
 * 中文否定几乎总是以「不/没/未/别/勿/…」结尾的多字词出现在动词前，
 * 所以在命中位置往前看几个字、判断是否以否定词收尾，比在后顾里穷举安全。
 */
internal object PhraseMatch {

    /** 取消类动词。不含「不开了」等自带否定的短语（它们由本对象按整词匹配） */
    private val RE_CANCEL = Regex("(取消|不开了|不办了|不搞了|作废|撤销)")

    /** 紧贴在动词前的否定/劝阻成分 */
    private val NEG_SUFFIX = Regex(
        "(?:不|没|未|别|勿|非|无|免|难|莫|甭" +
            "|不用|不必|无需|不能|不可|不得|不要|不会|无法|没有|尚未|还没" +
            "|避免|防止|禁止|拒绝|没必要|没有必要|以免|免得|省得)\\s*$"
    )

    /**
     * 动词前是否紧跟着否定成分。
     *
     * @param index 动词在原文中的起始下标
     */
    fun isNegatedBefore(text: String, index: Int): Boolean {
        if (index <= 0) return false
        val pre = text.substring(maxOf(0, index - 6), index)
        return NEG_SUFFIX.containsMatchIn(pre)
    }

    /** 找第一个**没被否定**的取消词 */
    fun findCancel(text: String): MatchResult? =
        RE_CANCEL.findAll(text).firstOrNull { !isNegatedBefore(text, it.range.first) }
}
