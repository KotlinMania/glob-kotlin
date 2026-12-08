package io.github.kotlinmania.glob

import io.github.kotlinmania.glob.CharSpecifier.CharRange
import io.github.kotlinmania.glob.CharSpecifier.SingleChar
import io.github.kotlinmania.glob.PatternToken.Char
import io.github.kotlinmania.rustlang.alloc.alloc.Global
import io.github.kotlinmania.rustlang.alloc.string.RustAllocString
import io.github.kotlinmania.rustlang.alloc.vec.Vec
import io.github.kotlinmania.rustlang.alloc.vec.new
import io.github.kotlinmania.rustlang.core.char.methods.eqIgnoreAsciiCase
import io.github.kotlinmania.rustlang.core.char.methods.isAscii
import io.github.kotlinmania.rustlang.core.char.methods.toAsciiLowercase
import io.github.kotlinmania.rustlang.core.cmp.cmp
import io.github.kotlinmania.rustlang.core.cmp.min
import io.github.kotlinmania.rustlang.core.result.Result
import io.github.kotlinmania.rustlang.core.slice.len
import io.github.kotlinmania.rustlang.core.str.len
import io.github.kotlinmania.rustlang.core.str.rustChars
import io.github.kotlinmania.rustlang.std.fs.metadata
import io.github.kotlinmania.rustlang.std.fs.readDir
import io.github.kotlinmania.rustlang.std.fs.symlinkMetadata
import io.github.kotlinmania.rustlang.std.path.Component
import io.github.kotlinmania.rustlang.std.path.Path
import io.github.kotlinmania.rustlang.std.path.PathBuf
import io.github.kotlinmania.rustlang.std.path.Prefix
import io.github.kotlinmania.rustlang.std.path.isSeparator

/**
 * Return an iterator that produces all the `Path`s that match the given
 * pattern using default match options, which may be absolute or relative to
 * the current working directory.
 *
 * This may return an error if the pattern is invalid.
 *
 * This method uses the default match options and is equivalent to calling
 * `globWith(pattern, MatchOptions.new())`. Use `globWith` directly if you
 * want to use non-default match options.
 *
 * When iterating, each result is a `GlobResult` which expresses the
 * possibility that there was an `IoError` when attempting to read the contents
 * of the matched path.  In other words, each item returned by the iterator
 * will either be an `Ok(Path)` if the path matched, or an `Err(GlobError)` if
 * the path (partially) matched _but_ its contents could not be read in order
 * to determine if its contents matched.
 *
 * See the `Paths` documentation for more information.
 *
 * # Examples
 *
 * Consider a directory `/ media / pictures` containing only the files
 * `kittens.jpg`, `puppies.jpg` and `hamsters.gif`:
 *
 * ```kotlin
 * import io.github.kotlinmania.rustlang.core.result.Result
 *
 * for (entry in glob("/media/pictures/ *.jpg").unwrap()) {
 *     when (entry) { is Result.Ok -> {
 *         val path = entry.okValue()
 *         println("${path.display()}")
 *     }; is Result.Err -> {
 *         val e = entry.errValue()
 *         println("$e")
 *     } }
 * }
 * ```
 *
 * The above code will print:
 *
 * ```ignore
 * /media/pictures/kittens.jpg
 * /media/pictures/puppies.jpg
 * ```
 *
 * If you want to ignore unreadable paths, you can use something like
 * `filterMap`:
 *
 * ```kotlin
 * import io.github.kotlinmania.rustlang.core.result.Result
 *
 * for (path in glob("/media/pictures/ *.jpg").unwrap().mapNotNull(Result.ok)) {
 *     println("${path.display()}")
 * }
 * ```
 * Paths are yielded in alphabetical order.
 */
public fun glob(pattern: String): Result<Paths, PatternError> = globWith(pattern, MatchOptions.new())

/**
 * Return an iterator that produces all the `Path`s that match the given
 * pattern using the specified match options, which may be absolute or relative
 * to the current working directory.
 *
 * This may return an error if the pattern is invalid.
 *
 * This function accepts Unix shell style patterns as described by
 * `Pattern.new(..)`.  The options given are passed through unchanged to
 * `Pattern.matchesWith(..)` with the exception that
 * `requireLiteralSeparator` is always set to `true` regardless of the value
 * passed to this function.
 *
 * Paths are yielded in alphabetical order.
 */
public fun globWith(pattern: String, options: MatchOptions): Result<Paths, PatternError> {
    fun checkWindowsVerbatim(p: Path): Boolean =
        when (val matchVal = p.components().next()) {
            is Component.Prefix -> {
                val (p1) = matchVal as Component.Prefix
                // Allow VerbatimDisk paths. std canonicalize() generates them, and they work fine
                p1.kind().isVerbatim() &&
                    when (val matchVal1 = p1.kind()) {
                        is Prefix.VerbatimDisk -> {
                            false
                        }
                        else -> {
                            true
                        }
                    }
            }
            else -> false
        }
    fun toScope(p: Path): PathBuf {
        // Note handle volume relative paths here
        return p.toPathBuf()
    }
    // make sure that the pattern is valid first, else early return with error
    when (val tryResult = Pattern.new(pattern)) { is Result.Ok -> tryResult.okValue(); is Result.Err -> return Result.Err<Paths, PatternError>(tryResult.errValue()) }
    val components = Path.new(pattern).components().peekable()
    while (true) {
        when (components.peek()) {
            is Component.Prefix -> {
                components.next()
            }
            Component.RootDir -> {
                components.next()
            }
            else -> { break }
        }
    }
    val rest = components.map({ s -> s.asOsStr() }).collect<PathBuf>()
    val normalizedPattern = Path.new(pattern).iter().collect<PathBuf>()
    val rootLen = normalizedPattern.toStr().unwrap().len() - rest.toStr().unwrap().len()
    val root =
        if (rootLen > 0) {
            Path.new(pattern.substring(0 until rootLen))
        } else {
            null
        }
    if (rootLen > 0 && checkWindowsVerbatim(root.unwrap())) {
        // Note: How do we want to handle verbatim paths? I'm inclined to
        // return nothing, since we can't very well find all UNC shares with a
        // 1-letter server name.
        return Result.Ok<Paths, PatternError>(Paths(dirPatterns = Vec.new(), requireDir = false, options = options, pendingTask = Vec.new(), scope = null))
    }
    val scope = root.mapOrElse({ PathBuf.from(".") }, ::toScope)
    val scope1 = PathWrapper.fromPath(scope)
    val dirPatterns = Vec.new<Pattern>()
    val components1 = pattern.substring(min(rootLen, pattern.length)).splitTerminator(isSeparator)
    for (component in components1) {
        dirPatterns.push(when (val tryResult = Pattern.new(component)) { is Result.Ok -> tryResult.okValue(); is Result.Err -> return Result.Err<Paths, PatternError>(tryResult.errValue()) })
    }
    if (rootLen == pattern.length) {
        dirPatterns.push(Pattern(original = RustAllocString.from(""), tokens = Vec.new(), isRecursive = false, hasMetachars = false))
    }
    val lastIsSeparator = pattern.rustChars().nextBack()?.let(isSeparator)
    val requireDir = lastIsSeparator == true
    val pendingTask = Vec.new<Result<Pair<PathWrapper, Int>, GlobError>>()
    return Result.Ok<Paths, PatternError>(Paths(dirPatterns = dirPatterns, requireDir = requireDir, options = options, pendingTask = pendingTask, scope = scope1))
}

// Fills `Note` with paths under `path` to be matched by `patterns[idx]`,
// special-casing patterns to match `.` and `..`, and avoiding `readdir()`
// calls when there are no metacharacters in the pattern.
internal fun fillTodo(pendingTask: Vec<Result<Pair<PathWrapper, Int>, GlobError>, Global>, patterns: List<Pattern>, idx: Int, path: PathWrapper, options: MatchOptions) {
    val add =
        { pendingTask1: Vec<Result<Pair<PathWrapper, Int>, GlobError>, Global>, nextPath: PathWrapper ->
            if (idx + 1 == patterns.size) {
                // We know it's good, so don't make the iterator match this path
                // against the pattern again. In particular, it can't match
                // . or .. globs since these never show up as path components.
                pendingTask1.push(Result.Ok(Pair(nextPath, Int.MAX_VALUE)))
            } else {
                fillTodo(pendingTask1, patterns, idx + 1, nextPath, options)
            }
        }
    val pattern = patterns[idx]
    val isDir = path.isDirectory
    val curdir = path.asRef() == Path.new(".")
    run {
        val matchVal = Pair(pattern.hasMetachars, isDir)
        when {
            matchVal.first == false -> {
                check(pattern.tokens.all({ tok -> when (tok) {
                    is PatternToken.Char -> true
                    else -> false
                } })) { "broken invariant: pattern has metachars but shouldn't" }
                val s = pattern.asStr()
                // This pattern component doesn't have any metacharacters, so we
                // don't need to read the current directory to know where to
                // continue. So instead of passing control back to the iterator,
                // we can just check for that one entry and potentially recurse
                // right away.
                val special = "." == s || ".." == s
                val nextPath =
                    if (curdir) {
                        PathBuf.from(s)
                    } else {
                        path.deref().join(s)
                    }
                val nextPath1 = PathWrapper.fromPath(nextPath)
                if ((special && isDir) || (!special && (metadata(nextPath1).isOk() || symlinkMetadata(nextPath1).isOk()))) {
                    add(pendingTask, nextPath1)
                }
            }
            matchVal.first == true && matchVal.second == true -> {
                val dirs =
                    readDir(path).andThen({ d ->
                        d.map({ e ->
                            e.map({ e1 ->
                                val path1 =
                                    if (curdir) {
                                        PathBuf.from(e1.path().fileName().unwrap())
                                    } else {
                                        e1.path()
                                    }
                                PathWrapper.fromDirEntry(path1, e1)
                            })
                        }).collect<Result<Vec>>()
                    })
                when (dirs) { is Result.Ok -> {
                    var children = dirs.okValue()
                    if (options.requireLiteralLeadingDot) {
                        children.retain({ x -> !x.fileName().unwrap().toStr().unwrap().startsWith('.') })
                    }
                    children.sortBy({ p1, p2 -> p2.fileName().cmp(p1.fileName()) })
                    pendingTask.extend(children.intoIter().map({ x -> Result.Ok(Pair(x, idx)) }))
                    // Matching the special directory entries . and .. that
                    // refer to the current and parent directory respectively
                    // requires that the pattern has a leading dot, even if the
                    // `MatchOptions` field `requireLiteralLeadingDot` is not
                    // set.
                    if (!pattern.tokens.isEmpty() && pattern.tokens.get(0) == Char('.')) {
                        for (special1 in listOf(".", "..")) {
                            if (pattern.matchesWith(special1, options)) {
                                add(pendingTask, PathWrapper.fromPath(path.deref().join(special1)))
                            }
                        }
                    }
                }; is Result.Err -> {
                    val e = dirs.errValue()
                    pendingTask.push(Result.Err(GlobError(path = path.toPathBuf(), error = e)))
                } }
            }
            else -> {
                // not a directory, nothing more to find
            }
        }
    }
}

internal fun parseCharSpecifiers(s: List<Char>): Vec<CharSpecifier, Global> {
    val cs = Vec.new<CharSpecifier>()
    var i = 0
    while (i < s.size) {
        if (i + 3 <= s.size && s[i + 1] == '-') {
            cs.push(CharRange(s[i], s[i + 2]))
            i += 3
        } else {
            cs.push(SingleChar(s[i]))
            i += 1
        }
    }
    return cs
}

internal fun inCharSpecifiers(specifiers: List<CharSpecifier>, c: Char, options: MatchOptions): Boolean {
    for (specifier in ArrayDeque(specifiers)) {
        when (specifier) {
            is CharSpecifier.SingleChar -> {
                val (sc) = specifier
                if (charsEq(c, sc, options.caseSensitive)) {
                    return true
                }
            }
            is CharSpecifier.CharRange -> {
                val (start, end) = specifier
                // Note: work with non-ascii chars properly (issue #1347)
                if (!options.caseSensitive && c.isAscii() && start.isAscii() && end.isAscii()) {
                    val start1 = start.toAsciiLowercase()
                    val end1 = end.toAsciiLowercase()
                    val startUp = start1.toUppercase().next()!!
                    val endUp = end1.toUppercase().next()!!
                    // only allow case insensitive matching when
                    // both start and end are within a-z or A-Z
                    if (start1 != startUp && end1 != endUp) {
                        val c1 = c.toAsciiLowercase()
                        if (c1 >= start1 && c1 <= end1) {
                            return true
                        }
                    }
                }
                if (c >= start && c <= end) {
                    return true
                }
            }
        }
    }
    return false
}

/**
 * A helper function to determine if two chars are (possibly case-insensitively) equal.
 */
internal fun charsEq(a: Char, b: Char, caseSensitive: Boolean): Boolean =
    if (false && isSeparator(a) && isSeparator(b)) {
        true
    } else if (!caseSensitive && a.isAscii() && b.isAscii()) {
        // Note: work with non-ascii chars properly (issue #9084)
        a.eqIgnoreAsciiCase(b)
    } else {
        a == b
    }
