package dev.echodesktop.core.util

/**
 * The text without the invisible mark (BOM) that Notepad and PowerShell may put at the start of a
 * file: a file edited by hand must be read like any other.
 */
fun String.withoutByteOrderMark(): String = removePrefix("\uFEFF")
