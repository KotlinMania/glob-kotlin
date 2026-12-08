package io.github.kotlinmania.glob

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
import io.github.kotlinmania.rustlang.alloc.string.RustAllocString
import io.github.kotlinmania.rustlang.alloc.vec.Vec
import io.github.kotlinmania.rustlang.alloc.vec.new
import io.github.kotlinmania.rustlang.core.clone.clone
import io.github.kotlinmania.rustlang.core.cmp.Ordering
import io.github.kotlinmania.rustlang.core.cmp.Ordering.Equal
import io.github.kotlinmania.rustlang.core.cmp.Ordering.Greater
import io.github.kotlinmania.rustlang.core.cmp.Ordering.Less
import io.github.kotlinmania.rustlang.core.convert.AsRef
import io.github.kotlinmania.rustlang.core.error.Error
import io.github.kotlinmania.rustlang.core.fmt.fmt
import io.github.kotlinmania.rustlang.core.mem.kmCompareValues
import io.github.kotlinmania.rustlang.core.result.Result
import io.github.kotlinmania.rustlang.core.slice.len
import io.github.kotlinmania.rustlang.core.str.len
import io.github.kotlinmania.rustlang.core.str.rustChars
import io.github.kotlinmania.rustlang.std.fs.DirEntry
import io.github.kotlinmania.rustlang.std.fs.metadata
import io.github.kotlinmania.rustlang.std.path.Path
import io.github.kotlinmania.rustlang.std.path.PathBuf
import io.github.kotlinmania.rustlang.std.path.isSeparator
import io.github.kotlinmania.rustlang.std.str.Chars

/**
 * An iterator that yields `Path`s from the filesystem that match a particular
 * pattern.
 *
 * Note that it yields `GlobResult` in order to report any `IoErrors` that may
 * arise during iteration. If a directory matches but is unreadable,
 * thereby preventing its contents from being checked for matches, a
 * `GlobError` is returned to express this.
 *
 * See the `glob` function for more details.
 */
public open class Paths internal constructor(
    dirPatternsCtorArg: Vec<Pattern, Global>,
    public var requireDir: Boolean,
    public var options: MatchOptions,
    pendingTaskCtorArg: Vec<Result<Pair<PathWrapper, Int>, GlobError>, Global>,
    public var scope: PathWrapper?,
) : Iterable<GlobResult> {
    public var dirPatterns: Vec<Pattern, Global> = dirPatternsCtorArg
        internal set

    public var pendingTask: Vec<Result<Pair<PathWrapper, Int>, GlobError>, Global> = pendingTaskCtorArg
        internal set

    override fun iterator(): Iterator<GlobResult> = object : AbstractIterator<GlobResult>() {
        override fun computeNext() {
            when (val v = this@Paths.next()) {
                null -> done()
                else -> setNext(v)
            }
        }
    }

    public open fun next(): GlobResult? {
        // the Note buffer hasn't been initialized yet, so it's done at this
        // point rather than in glob() so that the errors are unified that is,
        // failing to fill the buffer is an iteration error construction of the
        // iterator (i.e. glob()) only fails if it fails to compile the Pattern
        when (val matchVal = this.scope.also { this.scope = null }) {
            null -> {}
            else -> {
                val scope = matchVal
                if (!this.dirPatterns.isEmpty()) {
                    // Shouldn't happen, but we're using -1 as a special index.
                    check(this.dirPatterns.len() < Int.MAX_VALUE)
                    fillTodo(this.pendingTask, this.dirPatterns, 0, scope, this.options)
                }
            }
        }
        while (true) {
            if (this.dirPatterns.isEmpty() || this.pendingTask.isEmpty()) {
                return null
            }
            var (path, idx) =
                run {
                    val matchVal1 = this.pendingTask.pop()!!
                    when (matchVal1) { is Result.Ok -> {
                        val pair = matchVal1.okValue()
                        pair
                    }; is Result.Err -> {
                        val e = matchVal1.errValue()
                        return Result.Err(e)
                    } }
                }
            // idx -1: was already checked by fillTodo, maybe path was '.' or
            // '..' that we can't match here because of normalization.
            if (idx == Int.MAX_VALUE) {
                if (this.requireDir && !path.isDirectory) {
                    continue
                }
                return Result.Ok(path.intoPath())
            }
            if (this.dirPatterns.get(idx).isRecursive) {
                var next = idx
                // collapse consecutive recursive patterns
                while ((next + 1) < this.dirPatterns.len() && this.dirPatterns.get(next + 1).isRecursive) {
                    next += 1
                }
                if (path.isDirectory) {
                    // the path is a directory, so it's a match
                    // push this directory's contents
                    fillTodo(this.pendingTask, this.dirPatterns, next, path, this.options)
                    if (next == this.dirPatterns.len() - 1) {
                        // pattern ends in recursive pattern, so return this
                        // directory as a result
                        return Result.Ok(path.intoPath())
                    } else {
                        // advanced to the next pattern for this path
                        idx = next + 1
                    }
                } else if (next == this.dirPatterns.len() - 1) {
                    // not a directory and it's the last pattern, meaning no
                    // match
                    continue
                } else {
                    // advanced to the next pattern for this path
                    idx = next + 1
                }
            }
            // not recursive, so match normally
            if (this.dirPatterns.get(idx).matchesWith(when (val matchVal2 = path.fileName().andThen({ s -> s.toStr() })) {
                // Note (#9639): How do we handle non-utf8 filenames?
                // Ignore them for now; ideally we'd still match them
                // against a *
                null -> { continue }
                else -> {
                    val x = matchVal2
                    x
                }
            }, this.options)) {
                if (idx == this.dirPatterns.len() - 1) {
                    // it is not possible for a pattern to match a directory
                    // *AND* its children so we don't need to check the
                    // children
                    if (!this.requireDir || path.isDirectory) {
                        return Result.Ok(path.intoPath())
                    }
                } else {
                    fillTodo(this.pendingTask, this.dirPatterns, idx + 1, path, this.options)
                }
            }
        }
    }

    public companion object {
        public operator fun invoke(
            dirPatterns: Vec<Pattern, Global>,
            requireDir: Boolean,
            options: MatchOptions,
            pendingTask: Vec<Result<Pair<PathWrapper, Int>, GlobError>, Global>,
            scope: PathWrapper?,
        ): Paths = Paths(
            dirPatternsCtorArg = dirPatterns,
            requireDir = requireDir,
            options = options,
            pendingTaskCtorArg = pendingTask,
            scope = scope,
        )
    }
}

/**
 * A glob iteration error.
 *
 * This is typically returned when a particular path cannot be read
 * to determine if its contents match the glob pattern. This is possible
 * if the program lacks the appropriate permissions, for example.
 */
public open class GlobError(
    internal var path: PathBuf,
    internal var error: io.github.kotlinmania.rustlang.core.io.error.Error,
) : Error {
    /**
     * The Path that the error corresponds to.
     */
    public open fun path(): Path = this.path

    /**
     * The error in question.
     */
    public open fun error(): io.github.kotlinmania.rustlang.core.io.error.Error = this.error

    /**
     * Consumes self, returning the _raw_ underlying `io.Error`
     */
    public open fun intoError(): io.github.kotlinmania.rustlang.core.io.error.Error = this.error

    public override fun description(): String = this.error.description()

    public override fun cause(): Error? = this.error

    public open fun fmt(f: StringBuilder): Result<Unit, io.github.kotlinmania.rustlang.core.fmt.Error> = run { f.append("attempting to read `${this.path.display()}` resulted in an error: ${this.error}"); Result.Ok<Unit, io.github.kotlinmania.rustlang.core.fmt.Error>(Unit) }

    public companion object
}

public open class PathWrapper(
    public var path: PathBuf,
    public var isDirectory: Boolean,
) : AsRef<Path> {
    public open fun intoPath(): PathBuf = this.path

    public open fun deref(): Path = this.path.deref()

    public override fun asRef(): Path = this.path.asRef()

    public companion object {
        public fun fromDirEntry(path: PathBuf, e: DirEntry): PathWrapper {
            val isDirectory =
                ((e.fileType().ok()?.let({ fileType ->
                    // We need to use fs.metadata to resolve the actual path
                    // if it's a symlink.
                    if (fileType.isSymlink()) {
                        null
                    } else {
                        fileType.isDir()
                    }
                }) ?: { metadata(path).map({ m -> m.isDir() }).ok() }()) ?: false)
            return PathWrapper(path = path, isDirectory = isDirectory)
        }

        public fun fromPath(path: PathBuf): PathWrapper {
            val isDirectory = metadata(path).map({ m -> m.isDir() }).unwrapOr(false)
            return PathWrapper(path = path, isDirectory = isDirectory)
        }
    }
}

/**
 * A pattern parsing error.
 */
public open class PatternError(
    /**
     * The approximate character index of where the error occurred.
     */
    public var pos: Int,
    /**
     * A message describing the error.
     */
    public var msg: String,
) : Error {
    public override fun description(): String = this.msg

    public open fun fmt(f: StringBuilder): Result<Unit, io.github.kotlinmania.rustlang.core.fmt.Error> = run { f.append("Pattern syntax error near position ${this.pos}: ${this.msg}"); Result.Ok<Unit, io.github.kotlinmania.rustlang.core.fmt.Error>(Unit) }

    public companion object
}

/**
 * A compiled Unix shell style pattern.
 *
 * - `?` matches any single character.
 *
 * - `*` matches any (possibly empty) sequence of characters.
 *
 * - `* *` matches the current directory and arbitrary
 *   subdirectories. To match files in arbitrary subdirectories, use
 *   `** / *`.
 *
 *   This sequence **must** form a single path component, so both
 *   `* * a` and `b * *` are invalid and will result in an error.  A
 *   sequence of more than two consecutive `*` characters is also
 *   invalid.
 *
 * - `[...]` matches any character inside the brackets.  Character sequences
 *   can also specify ranges of characters, as ordered by Unicode, so e.g.
 *   `[0 - 9]` specifies any character between 0 and 9 inclusive. An unclosed
 *   bracket is invalid.
 *
 * - `[!...]` is the negation of `[...]`, i.e. it matches any characters
 *   **not** in the brackets.
 *
 * - The metacharacters `?`, `*`, `[`, `]` can be matched by using brackets
 *   (e.g. `[?]`).  When a `]` occurs immediately following `[` or `[!` then it
 *   is interpreted as being part of, rather then ending, the character set, so
 *   `]` and NOT `]` can be matched by `[]]` and `[!]]` respectively.  The `-`
 *   character can be specified inside a character sequence pattern by placing
 *   it at the start or the end, e.g. `[abc -]`.
 */
public open class Pattern internal constructor(
    public var original: RustAllocString,
    tokensCtorArg: Vec<PatternToken, Global>,
    public var isRecursive: Boolean,
    /**
     * A bool value that indicates whether the pattern contains any metacharacters.
     * We use this information for some fast path optimizations.
     */
    public var hasMetachars: Boolean,
) {
    public var tokens: Vec<PatternToken, Global> = tokensCtorArg
        internal set

    public open fun clone(): Pattern = Pattern(original, tokens, isRecursive, hasMetachars)

    /**
     * Show the original glob pattern.
     */
    public open fun fmt(f: StringBuilder): Result<Unit, io.github.kotlinmania.rustlang.core.fmt.Error> = this.original.fmt(f)

    /**
     * Return if the given `String` matches this `Pattern` using the default
     * match options (i.e. `MatchOptions.new()`).
     *
     * # Examples
     *
     * ```kotlin
     * check(Pattern.new("c?t").unwrap().matches("cat"))
     * check(Pattern.new("k[!e]tteh").unwrap().matches("kitteh"))
     * check(Pattern.new("d*g").unwrap().matches("doog"))
     * ```
     */
    public open fun matches(str: String): Boolean = this.matchesWith(str, MatchOptions.new())

    /**
     * Return if the given `Path`, when converted to a `String`, matches this
     * `Pattern` using the default match options (i.e. `MatchOptions.new()`).
     */
    public open fun matchesPath(path: Path): Boolean {
        // Note (#9639): This needs to handle non-utf8 paths
        return (path.toStr()?.let({ s -> this.matches(s) }) ?: false)
    }

    /**
     * Return if the given `String` matches this `Pattern` using the specified
     * match options.
     */
    public open fun matchesWith(str: String, options: MatchOptions): Boolean = this.matchesFrom(true, str.rustChars(), 0, options) == Match

    /**
     * Return if the given `Path`, when converted to a `String`, matches this
     * `Pattern` using the specified match options.
     */
    public open fun matchesPathWith(path: Path, options: MatchOptions): Boolean {
        // Note (#9639): This needs to handle non-utf8 paths
        return (path.toStr()?.let({ s -> this.matchesWith(s, options) }) ?: false)
    }

    /**
     * Access the original glob pattern.
     */
    public open fun asStr(): String = this.original.asStr()

    public open fun matchesFrom(followsSeparator: Boolean, file: Chars, i: Int, options: MatchOptions): MatchResult {
        var followsSeparator1 = followsSeparator
        for ((ti, token) in ((this.tokens).asSlice().subList(i, (this.tokens).len())).mapIndexed { index, item -> Pair(index, item) }) {
            when (token) {
                PatternToken.AnySequence, PatternToken.AnyRecursiveSequence -> {
                    // ** must be at the start.
                    check(when (token) {
                        PatternToken.AnyRecursiveSequence -> followsSeparator1
                        else -> true
                    })
                    // Empty match
                    when (val matchVal = this.matchesFrom(followsSeparator1, file.clone(), i + ti + 1, options)) {
                        MatchResult.SubPatternDoesntMatch -> Unit
                        // keep trying
                        else -> {
                            val m = matchVal
                            return m
                        }
                    }
                    while (true) {
                        val matchVal1 = file.next()
                        if (matchVal1 == null) break
                        val c = matchVal1
                        if (followsSeparator1 && options.requireLiteralLeadingDot && c == '.') {
                            return SubPatternDoesntMatch
                        }
                        followsSeparator1 = isSeparator(c)
                        when {
                            token == PatternToken.AnyRecursiveSequence && !followsSeparator1 -> { continue }
                            token == PatternToken.AnySequence && options.requireLiteralSeparator && followsSeparator1 -> {
                                return SubPatternDoesntMatch
                            }
                            else -> Unit
                        }
                        when (val matchVal2 = this.matchesFrom(followsSeparator1, file.clone(), i + ti + 1, options)) {
                            MatchResult.SubPatternDoesntMatch -> Unit
                            // keep trying
                            else -> {
                                val m1 = matchVal2
                                return m1
                            }
                        }
                    }
                }
                else -> {
                    val c2 =
                        when (val matchVal3 = file.next()) {
                            null -> { return EntirePatternDoesntMatch }
                            else -> {
                                val c1 = matchVal3
                                c1
                            }
                        }
                    val isSep = isSeparator(c2)
                    if (!when {
                        token == PatternToken.AnyChar && ((options.requireLiteralSeparator && isSep) || (followsSeparator1 && options.requireLiteralLeadingDot && c2 == '.')) -> {
                            false
                        }
                        token is PatternToken.AnyWithin && ((options.requireLiteralSeparator && isSep) || (followsSeparator1 && options.requireLiteralLeadingDot && c2 == '.')) -> {
                            false
                        }
                        token is PatternToken.AnyExcept && ((options.requireLiteralSeparator && isSep) || (followsSeparator1 && options.requireLiteralLeadingDot && c2 == '.')) -> {
                            false
                        }
                        token == PatternToken.AnyChar -> true
                        token is PatternToken.AnyWithin -> {
                            val (specifiers) = token
                            inCharSpecifiers(specifiers, c2, options)
                        }
                        token is PatternToken.AnyExcept -> {
                            val (specifiers1) = token
                            !inCharSpecifiers(specifiers1, c2, options)
                        }
                        token is PatternToken.Char -> {
                            val (c21) = token
                            charsEq(c2, c21, options.caseSensitive)
                        }
                        else -> error("unreachable")
                    }) {
                        return SubPatternDoesntMatch
                    }
                    followsSeparator1 = isSep
                }
            }
        }
        // Iter is fused.
        return if (file.next() == null) {
            Match
        } else {
            SubPatternDoesntMatch
        }
    }

    public companion object {
        public operator fun invoke(
            original: RustAllocString,
            tokens: Vec<PatternToken, Global>,
            isRecursive: Boolean,
            hasMetachars: Boolean,
        ): Pattern = Pattern(
            original = original,
            tokensCtorArg = tokens,
            isRecursive = isRecursive,
            hasMetachars = hasMetachars,
        )

        public fun default(): Pattern = Pattern(null as RustAllocString, Vec.new(), false, false)

        public fun fromStr(s: String): Result<Pattern, PatternError> = Pattern.new(s)

        /**
         * This function compiles Unix shell style patterns.
         *
         * An invalid glob pattern will yield a `PatternError`.
         */
        public fun new(pattern: String): Result<Pattern, PatternError> {
            val chars = Vec.from(pattern.rustChars().toList())
            val tokens = Vec.new<PatternToken>()
            var isRecursive = false
            var hasMetachars = false
            var i = 0
            while (i < chars.len()) {
                when (val matchVal = chars.get(i)) {
                    '?' -> {
                        hasMetachars = true
                        tokens.push(AnyChar)
                        i += 1
                    }
                    '*' -> {
                        hasMetachars = true
                        val old = i
                        while (i < chars.len() && chars.get(i) == '*') {
                            i += 1
                        }
                        val count = i - old
                        when (kmCompareValues(count, 2).let { cmpSign -> when { cmpSign < 0 -> Ordering.Less; cmpSign > 0 -> Ordering.Greater; else -> Ordering.Equal } }) {
                            Ordering.Greater -> {
                                return Result.Err<Pattern, PatternError>(PatternError(pos = old + 2, msg = ERROR_WILDCARDS))
                            }
                            Ordering.Equal -> {
                                // ** can only be an entire path component
                                // i.e. a//b is valid, but a** /b or a/ **b is not
                                // invalid matches are treated literally
                                val isValid =
                                    if (i == 2 || isSeparator(chars.get(i - count - 1))) {
                                        // it ends in a '/'
                                        if (i < chars.len() && isSeparator(chars.get(i))) {
                                            i += 1
                                            true
                                            // or the pattern ends here
                                            // this enables the existing globbing mechanism
                                        } else if (i == chars.len()) {
                                            true
                                            // `* *` ends in non-separator
                                        } else {
                                            return Result.Err<Pattern, PatternError>(PatternError(pos = i, msg = ERROR_RECURSIVE_WILDCARDS))
                                        }
                                        // `* *` begins with non-separator
                                    } else {
                                        return Result.Err<Pattern, PatternError>(PatternError(pos = old - 1, msg = ERROR_RECURSIVE_WILDCARDS))
                                    }
                                if (isValid) {
                                    // collapse consecutive AnyRecursiveSequence to a
                                    // single one
                                    val tokensLen = tokens.len()
                                    if (!(tokensLen > 1 && tokens.get(tokensLen - 1) == AnyRecursiveSequence)) {
                                        isRecursive = true
                                        tokens.push(AnyRecursiveSequence)
                                    }
                                }
                            }
                            Ordering.Less -> tokens.push(AnySequence)
                        }
                    }
                    '[' -> {
                        hasMetachars = true
                        if (i + 4 <= chars.len() && chars.get(i + 1) == '!') {
                            when (val matchVal1 = ((chars).asSlice().subList(i + 3, (chars).len())).indexOfFirst({ x -> x == ']' }).takeIf { it >= 0 }) {
                                null -> Unit
                                else -> {
                                    val j = matchVal1
                                    val chars1 = ((chars).asSlice().subList(i + 2, i + 3 + j))
                                    val cs = parseCharSpecifiers(chars1)
                                    tokens.push(AnyExcept(cs))
                                    i += j + 4
                                    continue
                                }
                            }
                        } else if (i + 3 <= chars.len() && chars.get(i + 1) != '!') {
                            when (val matchVal2 = ((chars).asSlice().subList(i + 2, (chars).len())).indexOfFirst({ x -> x == ']' }).takeIf { it >= 0 }) {
                                null -> Unit
                                else -> {
                                    val j1 = matchVal2
                                    val cs1 = parseCharSpecifiers(((chars).asSlice().subList(i + 1, i + 2 + j1)))
                                    tokens.push(AnyWithin(cs1))
                                    i += j1 + 3
                                    continue
                                }
                            }
                        }
                        // if we get here then this is not a valid range pattern
                        return Result.Err<Pattern, PatternError>(PatternError(pos = i, msg = ERROR_INVALID_RANGE))
                    }
                    else -> {
                        val c = matchVal
                        tokens.push(Char(c))
                        i += 1
                    }
                }
            }
            return Result.Ok<Pattern, PatternError>(Pattern(tokens = tokens, original = RustAllocString.from(pattern), isRecursive = isRecursive, hasMetachars = hasMetachars))
        }

        /**
         * Escape metacharacters within the given string by surrounding them in
         * brackets. The resulting string will, when compiled into a `Pattern`,
         * match the input string and nothing else.
         */
        public fun escape(s: String): RustAllocString {
            val escaped = RustAllocString.new()
            for (c in s.rustChars()) {
                when (c) {
                    // note that ! does not need escaping because it is only special
                    // inside brackets
                    '?', '*', '[', ']' -> {
                        escaped.push('[')
                        escaped.push(c)
                        escaped.push(']')
                    }
                    else -> {
                        val c1 = c
                        escaped.push(c1)
                    }
                }
            }
            return escaped
        }
    }
}

/**
 * Configuration options to modify the behaviour of `Pattern.matchesWith(..)`.
 */
public open class MatchOptions(
    /**
     * Whether or not patterns should be matched in a case-sensitive manner.
     * This currently only considers upper/lower case relationships between
     * ASCII characters, but in future this might be extended to work with
     * Unicode.
     */
    public var caseSensitive: Boolean,
    /**
     * Whether or not path-component separator characters (e.g. `/` on
     * Posix) must be matched by a literal `/`, rather than by `*` or `?` or
     * `[...]`.
     */
    public var requireLiteralSeparator: Boolean,
    /**
     * Whether or not paths that contain components that start with a `.`
     * will require that `.` appears literally in the pattern; `*`, `?`, `* *`,
     * or `[...]` will not match. This is useful because such files are
     * conventionally considered hidden on Unix systems and it might be
     * desirable to skip them when listing files.
     */
    public var requireLiteralLeadingDot: Boolean,
) {
    public open fun clone(): MatchOptions = MatchOptions(caseSensitive, requireLiteralSeparator, requireLiteralLeadingDot)

    public companion object {
        public fun default(): MatchOptions = MatchOptions(false, false, false)

        // Note: Consider unity the behavior with `default()` in a next major release.

        /**
         * Constructs a new `MatchOptions` with default field values. This is used
         * when calling functions that do not take an explicit `MatchOptions`
         * parameter.
         *
         * This function always returns this value:
         *
         * ```rust,ignore
         * MatchOptions {
         *     caseSensitive: true,
         *     requireLiteralSeparator: false,
         *     requireLiteralLeadingDot: false
         * }
         * ```
         *
         * # Note
         * The behavior of this method doesn't match `default()`s. This returns
         * `caseSensitive` as `true` while `default()` does it as `false`.
         */
        public fun new(): MatchOptions = MatchOptions(caseSensitive = true, requireLiteralSeparator = false, requireLiteralLeadingDot = false)
    }
}
