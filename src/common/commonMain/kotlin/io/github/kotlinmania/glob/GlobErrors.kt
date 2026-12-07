// Copyright 2014 The Rust Project Developers. See the COPYRIGHT
// file at the top-level directory of this distribution and at
// http://rust-lang.org/COPYRIGHT.
//
// Licensed under the Apache License, Version 2.0 <LICENSE-APACHE or
// http://www.apache.org/licenses/LICENSE-2.0> or the MIT license
// <LICENSE-MIT or http://opensource.org/licenses/MIT>, at your
// option. This file may not be copied, modified, or distributed
// except according to those terms.

package io.github.kotlinmania.glob

/**
 * A glob iteration error.
 *
 * This is typically returned when a particular path cannot be read
 * to determine if its contents match the glob pattern. This is possible
 * if the program lacks the appropriate permissions, for example.
 */
class GlobError internal constructor(
    private val pathStr: String,
    private val errorMessage: String,
) {
    /** The path that the error corresponds to. */
    fun path(): String = pathStr

    /** Human-readable description of the underlying I/O error. */
    fun errorMessage(): String = errorMessage

    override fun toString(): String = "attempting to read `$pathStr` resulted in an error: $errorMessage"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GlobError) return false
        return pathStr == other.pathStr && errorMessage == other.errorMessage
    }

    override fun hashCode(): Int = 31 * pathStr.hashCode() + errorMessage.hashCode()
}

/**
 * A glob iteration result.
 *
 * This represents either a matched path or a glob iteration error, such as
 * failing to read a particular directory's contents. A sealed result keeps the
 * path and error cases explicit on every target.
 */
sealed class GlobResult {
    /** The pattern matched [path]. */
    data class Ok(
        val path: String,
    ) : GlobResult()

    /** An I/O error prevented determining whether the path matched. */
    data class Err(
        val error: GlobError,
    ) : GlobResult()
}

/** A pattern parsing error. */
class PatternError(
    /** The approximate character index of where the error occurred. */
    val pos: Int,
    /** A message describing the error. */
    val msg: String,
) : Exception("Pattern syntax error near position $pos: $msg")
