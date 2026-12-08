package io.github.kotlinmania.glob

import io.github.kotlinmania.rustlang.alloc.string.RustAllocString
import io.github.kotlinmania.rustlang.core.str.rustChars
import io.github.kotlinmania.rustlang.std.path.Path

// Support for matching file paths against Unix shell style patterns.
//
// The `glob` and `globWith` functions allow querying the filesystem for all
// files that match a particular pattern (similar to the libc `glob` function).
// The methods on the `Pattern` type provide functionality for checking if
// individual paths match a particular pattern (similar to the libc `fnmatch`
// function).
//
// For consistency across platforms, and for Windows support, this module
// is implemented entirely in Rust rather than deferring to the libc
// `glob`/`fnmatch` functions.
//
// # Examples
//
// To print all jpg files in `/ media /` and all of its subdirectories.
//
// ```kotlin
// import io.github.kotlinmania.rustlang.core.result.Result
//
// for (entry in glob("/media/ ** / *.jpg").expect("Failed to read glob pattern")) {
//     when (entry) { is Result.Ok<*, *> -> {
//         val path = entry.okValue()
//         println("${path.display()}")
//     }; is Result.Err<*, *> -> {
//         val e = entry.errValue()
//         println("$e")
//     } }
// }
// ```
//
// To print all files containing the letter "a", case insensitive, in a `local`
// directory relative to the current working directory. This ignores errors
// instead of printing them.
//
// ```kotlin
// import io.github.kotlinmania.rustlang.core.result.Result
//
// val options = MatchOptions(caseSensitive = false, requireLiteralSeparator = false, requireLiteralLeadingDot = false)
// for (entry in globWith("local/ *a*", options).unwrap()) {
//     if (entry is Result.Ok<*, *>) {
//         val path = entry.okValue()
//         println("${path.display()}")
//     }
// }
// ```

public class GlobInlineTests {
    @kotlin.test.Test
    public fun testPatternFromStr() {
        check("a*b".parse<Pattern>().unwrap().matches("a_b"))
        check("a/**b".parse<Pattern>().unwrapErr().pos == 4)
    }

    @kotlin.test.Test
    public fun testWildcardErrors() {
        check(Pattern.new("a/**b").unwrapErr().pos == 4)
        check(Pattern.new("a/bc**").unwrapErr().pos == 3)
        check(Pattern.new("a/*****").unwrapErr().pos == 4)
        check(Pattern.new("a/b**c**d").unwrapErr().pos == 2)
        check(Pattern.new("a**b").unwrapErr().pos == 0)
    }

    @kotlin.test.Test
    public fun testUnclosedBracketErrors() {
        check(Pattern.new("abc[def").unwrapErr().pos == 3)
        check(Pattern.new("abc[!def").unwrapErr().pos == 3)
        check(Pattern.new("abc[").unwrapErr().pos == 3)
        check(Pattern.new("abc[!").unwrapErr().pos == 3)
        check(Pattern.new("abc[d").unwrapErr().pos == 3)
        check(Pattern.new("abc[!d").unwrapErr().pos == 3)
        check(Pattern.new("abc[]").unwrapErr().pos == 3)
        check(Pattern.new("abc[!]").unwrapErr().pos == 3)
    }

    @kotlin.test.Test
    public fun testGlobErrors() {
        check(glob("a/**b").err().unwrap().pos == 4)
        check(glob("abc[def").err().unwrap().pos == 3)
    }

    @kotlin.test.Test
    public fun testWildcards() {
        check(Pattern.new("a*b").unwrap().matches("a_b"))
        check(Pattern.new("a*b*c").unwrap().matches("abc"))
        check(!Pattern.new("a*b*c").unwrap().matches("abcd"))
        check(Pattern.new("a*b*c").unwrap().matches("a_b_c"))
        check(Pattern.new("a*b*c").unwrap().matches("a___b___c"))
        check(Pattern.new("abc*abc*abc").unwrap().matches("abcabcabcabcabcabcabc"))
        check(!Pattern.new("abc*abc*abc").unwrap().matches("abcabcabcabcabcabcabca"))
        check(Pattern.new("a*a*a*a*a*a*a*a*a").unwrap().matches("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
        check(Pattern.new("a*b[xyz]c*d").unwrap().matches("abxcdbxcddd"))
    }

    @kotlin.test.Test
    public fun testRecursiveWildcards() {
        val pat = Pattern.new("some/**/needle.txt").unwrap()
        check(pat.matches("some/needle.txt"))
        check(pat.matches("some/one/needle.txt"))
        check(pat.matches("some/one/two/needle.txt"))
        check(pat.matches("some/other/needle.txt"))
        check(!pat.matches("some/other/notthis.txt"))
        // a single ** should be valid, for globs
        // Should accept anything
        val pat1 = Pattern.new("**").unwrap()
        check(pat1.isRecursive)
        check(pat1.matches("abcde"))
        check(pat1.matches(""))
        check(pat1.matches(".asdf"))
        check(pat1.matches("/x/.asdf"))
        // collapse consecutive wildcards
        val pat2 = Pattern.new("some/**/**/needle.txt").unwrap()
        check(pat2.matches("some/needle.txt"))
        check(pat2.matches("some/one/needle.txt"))
        check(pat2.matches("some/one/two/needle.txt"))
        check(pat2.matches("some/other/needle.txt"))
        check(!pat2.matches("some/other/notthis.txt"))
        // ** can begin the pattern
        val pat3 = Pattern.new("**/test").unwrap()
        check(pat3.matches("one/two/test"))
        check(pat3.matches("one/test"))
        check(pat3.matches("test"))
        // / ** can begin the pattern
        val pat4 = Pattern.new("/**/test").unwrap()
        check(pat4.matches("/one/two/test"))
        check(pat4.matches("/one/test"))
        check(pat4.matches("/test"))
        check(!pat4.matches("/one/notthis"))
        check(!pat4.matches("/notthis"))
        // Only start sub-patterns on start of path segment.
        val pat5 = Pattern.new("**/.*").unwrap()
        check(pat5.matches(".abc"))
        check(pat5.matches("abc/.abc"))
        check(!pat5.matches("ab.c"))
        check(!pat5.matches("abc/ab.c"))
    }

    @kotlin.test.Test
    public fun testLotsOfFiles() {
        // this is a good test because it touches lots of differently named files
        glob("/*/*/*/*").unwrap().skip(10000).next()
    }

    @kotlin.test.Test
    public fun testRangePattern() {
        val pat = Pattern.new("a[0-9]b").unwrap()
        for (i in 0 until 10) {
            check(pat.matches((RustAllocString.from("a${i}b")).asStr()))
        }
        check(!pat.matches("a_b"))
        val pat1 = Pattern.new("a[!0-9]b").unwrap()
        for (i1 in 0 until 10) {
            check(!pat1.matches((RustAllocString.from("a${i1}b")).asStr()))
        }
        check(pat1.matches("a_b"))
        val pats = listOf("[a-z123]", "[1a-z23]", "[123a-z]")
        for (p in ArrayDeque(pats)) {
            val pat2 = Pattern.new(p).unwrap()
            for (c in "abcdefghijklmnopqrstuvwxyz".rustChars()) {
                check(pat2.matches(c.toString()))
            }
            for (c1 in "ABCDEFGHIJKLMNOPQRSTUVWXYZ".rustChars()) {
                val options = MatchOptions.new().let { structBase0 -> MatchOptions(caseSensitive = false, requireLiteralSeparator = structBase0.requireLiteralSeparator, requireLiteralLeadingDot = structBase0.requireLiteralLeadingDot) }
                check(pat2.matchesWith(c1.toString(), options))
            }
            check(pat2.matches("1"))
            check(pat2.matches("2"))
            check(pat2.matches("3"))
        }
        val pats1 = listOf("[abc-]", "[-abc]", "[a-c-]")
        for (p1 in ArrayDeque(pats1)) {
            val pat3 = Pattern.new(p1).unwrap()
            check(pat3.matches("a"))
            check(pat3.matches("b"))
            check(pat3.matches("c"))
            check(pat3.matches("-"))
            check(!pat3.matches("d"))
        }
        val pat4 = Pattern.new("[2-1]").unwrap()
        check(!pat4.matches("1"))
        check(!pat4.matches("2"))
        check(Pattern.new("[-]").unwrap().matches("-"))
        check(!Pattern.new("[!-]").unwrap().matches("-"))
    }

    @kotlin.test.Test
    public fun testPatternMatches() {
        val txtPat = Pattern.new("*hello.txt").unwrap()
        check(txtPat.matches("hello.txt"))
        check(txtPat.matches("gareth_says_hello.txt"))
        check(txtPat.matches("some/path/to/hello.txt"))
        check(txtPat.matches("some\\path\\to\\hello.txt"))
        check(txtPat.matches("/an/absolute/path/to/hello.txt"))
        check(!txtPat.matches("hello.txt-and-then-some"))
        check(!txtPat.matches("goodbye.txt"))
        val dirPat = Pattern.new("*some/path/to/hello.txt").unwrap()
        check(dirPat.matches("some/path/to/hello.txt"))
        check(dirPat.matches("a/bigger/some/path/to/hello.txt"))
        check(!dirPat.matches("some/path/to/hello.txt-and-then-some"))
        check(!dirPat.matches("some/other/path/to/hello.txt"))
    }

    @kotlin.test.Test
    public fun testPatternEscape() {
        val s = "_[_]_?_*_!_"
        check(Pattern.escape(s) == RustAllocString.from("_[[]_[]]_[?]_[*]_!_"))
        check(Pattern.new(Pattern.escape(s).asStr()).unwrap().matches(s))
    }

    @kotlin.test.Test
    public fun testPatternMatchesCaseInsensitive() {
        val pat = Pattern.new("aBcDeFg").unwrap()
        val options = MatchOptions(caseSensitive = false, requireLiteralSeparator = false, requireLiteralLeadingDot = false)
        check(pat.matchesWith("aBcDeFg", options))
        check(pat.matchesWith("abcdefg", options))
        check(pat.matchesWith("ABCDEFG", options))
        check(pat.matchesWith("AbCdEfG", options))
    }

    @kotlin.test.Test
    public fun testPatternMatchesCaseInsensitiveRange() {
        val patWithin = Pattern.new("[a]").unwrap()
        val patExcept = Pattern.new("[!a]").unwrap()
        val optionsCaseInsensitive = MatchOptions(caseSensitive = false, requireLiteralSeparator = false, requireLiteralLeadingDot = false)
        val optionsCaseSensitive = MatchOptions(caseSensitive = true, requireLiteralSeparator = false, requireLiteralLeadingDot = false)
        check(patWithin.matchesWith("a", optionsCaseInsensitive))
        check(patWithin.matchesWith("A", optionsCaseInsensitive))
        check(!patWithin.matchesWith("A", optionsCaseSensitive))
        check(!patExcept.matchesWith("a", optionsCaseInsensitive))
        check(!patExcept.matchesWith("A", optionsCaseInsensitive))
        check(patExcept.matchesWith("A", optionsCaseSensitive))
    }

    @kotlin.test.Test
    public fun testPatternMatchesRequireLiteralSeparator() {
        val optionsRequireLiteral = MatchOptions(caseSensitive = true, requireLiteralSeparator = true, requireLiteralLeadingDot = false)
        val optionsNotRequireLiteral = MatchOptions(caseSensitive = true, requireLiteralSeparator = false, requireLiteralLeadingDot = false)
        check(Pattern.new("abc/def").unwrap().matchesWith("abc/def", optionsRequireLiteral))
        check(!Pattern.new("abc?def").unwrap().matchesWith("abc/def", optionsRequireLiteral))
        check(!Pattern.new("abc*def").unwrap().matchesWith("abc/def", optionsRequireLiteral))
        check(!Pattern.new("abc[/]def").unwrap().matchesWith("abc/def", optionsRequireLiteral))
        check(Pattern.new("abc/def").unwrap().matchesWith("abc/def", optionsNotRequireLiteral))
        check(Pattern.new("abc?def").unwrap().matchesWith("abc/def", optionsNotRequireLiteral))
        check(Pattern.new("abc*def").unwrap().matchesWith("abc/def", optionsNotRequireLiteral))
        check(Pattern.new("abc[/]def").unwrap().matchesWith("abc/def", optionsNotRequireLiteral))
    }

    @kotlin.test.Test
    public fun testPatternMatchesRequireLiteralLeadingDot() {
        val optionsRequireLiteralLeadingDot = MatchOptions(caseSensitive = true, requireLiteralSeparator = false, requireLiteralLeadingDot = true)
        val optionsNotRequireLiteralLeadingDot = MatchOptions(caseSensitive = true, requireLiteralSeparator = false, requireLiteralLeadingDot = false)
        val f =
            { options ->
                Pattern.new("*.txt").unwrap().matchesWith(".hello.txt", options)
            }
        check(f(optionsNotRequireLiteralLeadingDot))
        check(!f(optionsRequireLiteralLeadingDot))
        val f1 =
            { options ->
                Pattern.new(".*.*").unwrap().matchesWith(".hello.txt", options)
            }
        check(f1(optionsNotRequireLiteralLeadingDot))
        check(f1(optionsRequireLiteralLeadingDot))
        val f2 =
            { options ->
                Pattern.new("aaa/bbb/*").unwrap().matchesWith("aaa/bbb/.ccc", options)
            }
        check(f2(optionsNotRequireLiteralLeadingDot))
        check(!f2(optionsRequireLiteralLeadingDot))
        val f3 =
            { options ->
                Pattern.new("aaa/bbb/*").unwrap().matchesWith("aaa/bbb/c.c.c.", options)
            }
        check(f3(optionsNotRequireLiteralLeadingDot))
        check(f3(optionsRequireLiteralLeadingDot))
        val f4 =
            { options ->
                Pattern.new("aaa/bbb/.*").unwrap().matchesWith("aaa/bbb/.ccc", options)
            }
        check(f4(optionsNotRequireLiteralLeadingDot))
        check(f4(optionsRequireLiteralLeadingDot))
        val f5 =
            { options ->
                Pattern.new("aaa/?bbb").unwrap().matchesWith("aaa/.bbb", options)
            }
        check(f5(optionsNotRequireLiteralLeadingDot))
        check(!f5(optionsRequireLiteralLeadingDot))
        val f6 =
            { options ->
                Pattern.new("aaa/[.]bbb").unwrap().matchesWith("aaa/.bbb", options)
            }
        check(f6(optionsNotRequireLiteralLeadingDot))
        check(!f6(optionsRequireLiteralLeadingDot))
        val f7 = { options -> Pattern.new("**/*").unwrap().matchesWith(".bbb", options) }
        check(f7(optionsNotRequireLiteralLeadingDot))
        check(!f7(optionsRequireLiteralLeadingDot))
    }

    @kotlin.test.Test
    public fun testMatchesPath() {
        // on windows, (Path.new("a/b").asStr().unwrap() == "a\\b"), so this
        // tests that / and \ are considered equivalent on windows
        check(Pattern.new("a/b").unwrap().matchesPath(Path.new("a/b")))
    }

    @kotlin.test.Test
    public fun testPathJoin() {
        val pattern = Path.new("one").join(Path.new("**/*.rs"))
        check(Pattern.new(pattern.toStr().unwrap()).isOk())
    }
}
