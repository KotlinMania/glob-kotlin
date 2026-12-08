package io.github.kotlinmania.glob

import io.github.kotlinmania.glob.CharSpecifier.CharRange
import io.github.kotlinmania.glob.CharSpecifier.SingleChar
import io.github.kotlinmania.glob.MatchResult.EntirePatternDoesntMatch
import io.github.kotlinmania.glob.MatchResult.Match
import io.github.kotlinmania.glob.MatchResult.SubPatternDoesntMatch
import io.github.kotlinmania.glob.PatternToken.AnyChar
import io.github.kotlinmania.glob.PatternToken.AnyExcept
import io.github.kotlinmania.glob.PatternToken.AnyRecursiveSequence
import io.github.kotlinmania.glob.PatternToken.AnySequence
import io.github.kotlinmania.glob.PatternToken.AnyWithin
import io.github.kotlinmania.glob.PatternToken.Char
import io.github.kotlinmania.rustlang.alloc.alloc.Global
import io.github.kotlinmania.rustlang.alloc.vec.Vec
import io.github.kotlinmania.rustlang.core.result.Result
import io.github.kotlinmania.rustlang.std.path.PathBuf

/**
 * An alias for a glob iteration result.
 *
 * This represents either a matched path or a glob iteration error,
 * such as failing to read a particular directory's contents.
 */
public typealias GlobResult = Result<PathBuf, GlobError>

public sealed class PatternToken {
    public data class Char(public var value: kotlin.Char) : PatternToken()
    public data object AnyChar : PatternToken()
    public data object AnySequence : PatternToken()
    public data object AnyRecursiveSequence : PatternToken()
    public class AnyWithin internal constructor(valueCtorArg: Vec<CharSpecifier, Global>) : PatternToken() {
        public var value: Vec<CharSpecifier, Global> = valueCtorArg
            internal set

        public operator fun component1(): Vec<CharSpecifier, Global> = this.value

        public fun copy(value: Vec<CharSpecifier, Global> = this.value): AnyWithin = AnyWithin(valueCtorArg = value)

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is AnyWithin) return false
            if (this.value != other.value) return false
            return true
        }

        override fun hashCode(): Int = this.value.hashCode()

        public companion object {
            public operator fun invoke(
                value: Vec<CharSpecifier, Global>,
            ): AnyWithin = AnyWithin(
                valueCtorArg = value,
            )
        }
    }
    public class AnyExcept internal constructor(valueCtorArg: Vec<CharSpecifier, Global>) : PatternToken() {
        public var value: Vec<CharSpecifier, Global> = valueCtorArg
            internal set

        public operator fun component1(): Vec<CharSpecifier, Global> = this.value

        public fun copy(value: Vec<CharSpecifier, Global> = this.value): AnyExcept = AnyExcept(valueCtorArg = value)

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is AnyExcept) return false
            if (this.value != other.value) return false
            return true
        }

        override fun hashCode(): Int = this.value.hashCode()

        public companion object {
            public operator fun invoke(
                value: Vec<CharSpecifier, Global>,
            ): AnyExcept = AnyExcept(
                valueCtorArg = value,
            )
        }
    }

    public fun rustEquals(other: PatternToken): Boolean = this == other
}

public sealed class CharSpecifier {
    public data class SingleChar(public var value: Char) : CharSpecifier()
    public data class CharRange(public var field0: Char, public var field1: Char) : CharSpecifier()

    public fun rustEquals(other: CharSpecifier): Boolean = this == other
}

public sealed class MatchResult {
    public data object Match : MatchResult()
    public data object SubPatternDoesntMatch : MatchResult()
    public data object EntirePatternDoesntMatch : MatchResult()

    public fun rustEquals(other: MatchResult): Boolean = this == other

    private fun kmDiscriminant(): Int =
        when (this) {
        Match -> 0
        SubPatternDoesntMatch -> 1
        EntirePatternDoesntMatch -> 2
        }

    public fun toByte(): Byte = kmDiscriminant().toByte()

    public fun toUByte(): UByte = kmDiscriminant().toUByte()

    public fun toShort(): Short = kmDiscriminant().toShort()

    public fun toUShort(): UShort = kmDiscriminant().toUShort()

    public fun toInt(): Int = kmDiscriminant()

    public fun toUInt(): UInt = kmDiscriminant().toUInt()

    public fun toLong(): Long = kmDiscriminant().toLong()

    public fun toULong(): ULong = kmDiscriminant().toULong()
}
