/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * This program is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option)
 * any later version.
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox.skin

import java.io.ByteArrayInputStream
import java.io.DataInputStream

/**
 * One element of a parsed skin: Rockbox lib/skin_parser's struct skin_element.
 * [children] are lists of elements (a viewport's lines, a line's contents,
 * a conditional's branches, an alternator's sublines).
 */
class Node(
    val type: Int,
    val line: Int,
    /** The tag's name ("pb", "Vd"), for TAG and VIEWPORT; null otherwise. */
    val tag: String?,
    val params: List<Param>,
    /** The text of a TEXT element. */
    val text: String?,
    val children: List<List<Node>>,
) {
    companion object {
        // enum skin_element_type
        const val VIEWPORT = 0
        const val LINE_ALTERNATOR = 1
        const val LINE = 2
        const val CONDITIONAL = 3
        const val TAG = 4
        const val TEXT = 5
        const val COMMENT = 6
    }
}

/** struct skin_tag_parameter. Rockbox keeps DECIMAL and PERCENT as tenths in [num]. */
class Param(val kind: Int, val typeCode: Char, val num: Int, val str: String?, val code: List<Node>?) {
    val isDefault get() = kind == DEFAULT
    companion object {
        const val INTEGER = 0
        const val DECIMAL = 1
        const val PERCENT = 2
        const val STRING = 3
        const val CODE = 4
        const val DEFAULT = 5
    }
}

/** Rockbox's skin parser (compiled in from lib/skin_parser) behind one JNI call. */
object SkinParser {
    sealed class Result {
        /** The skin's viewports, the implicit default one first. */
        class Ok(val viewports: List<Node>) : Result()
        /** skin_error_line() and skin_error_message(). */
        class Error(val line: Int, val message: String) : Result()
    }

    private val library by lazy { System.loadLibrary("folkbox") }

    @JvmStatic private external fun nativeParse(doc: ByteArray): ByteArray?

    /** The parser keeps its error in globals, so one parse at a time. */
    @Synchronized
    fun parse(doc: ByteArray): Result {
        library
        val bytes = nativeParse(doc) ?: return Result.Error(0, "out of memory")
        return decode(bytes)
    }

    /** The bytes skin_jni.c writes (see there), back into [Node]s. */
    fun decode(bytes: ByteArray): Result {
        val i = DataInputStream(ByteArrayInputStream(bytes))
        fun str(): String? {
            val n = i.readInt()
            if (n == 0) return null
            val b = ByteArray(n)
            i.readFully(b)
            return String(b, Charsets.UTF_8)
        }
        fun list(): List<Node> {
            val n = i.readInt()
            return List(n) {
                val type = i.readUnsignedByte()
                val line = i.readInt()
                val tag = str()
                val params = List(i.readUnsignedByte()) {
                    val kind = i.readUnsignedByte()
                    val code = i.readUnsignedByte().toChar()
                    when (kind) {
                        Param.INTEGER, Param.DECIMAL, Param.PERCENT -> Param(kind, code, i.readInt(), null, null)
                        Param.STRING -> Param(kind, code, 0, str() ?: "", null)
                        Param.CODE -> Param(kind, code, 0, null, list())
                        else -> Param(kind, code, 0, null, null)
                    }
                }
                val text = str()
                val children = List(i.readInt()) { list() }
                Node(type, line, tag, params, text, children)
            }
        }
        return if (i.readUnsignedByte() == 0) Result.Ok(list())
        else {
            val line = i.readInt()
            val msg = str()
            if (msg.isNullOrEmpty()) Result.Error(0, "empty skin") else Result.Error(line, msg)
        }
    }
}
