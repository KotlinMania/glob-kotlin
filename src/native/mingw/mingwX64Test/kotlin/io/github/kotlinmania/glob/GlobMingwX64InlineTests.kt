package io.github.kotlinmania.glob

import io.github.kotlinmania.rustlang.std.env.currentDir
import io.github.kotlinmania.rustlang.std.path.Component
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

public class GlobMingwX64InlineTests {
    @kotlin.test.Test
    public fun testAbsolutePattern() {
        fun win() {
            // check windows absolute paths with host/device components
            val rootWithDevice =
                currentDir().ok()?.let({ p -> when (val matchVal = p.components().next()!!) {
                    is Component.Prefix -> {
                        val (prefixComponent) = matchVal
                        val path = Path.new(prefixComponent.asOsStr()).join("*")
                        path.toPathBuf()
                    }
                    else -> error("no prefix in this path")
                } })!!
            // Note (#9639): This needs to handle non-utf8 paths
            check(glob(rootWithDevice.asOsStr().toStr().unwrap()).unwrap().next() != null)
        }
        check(glob("/").unwrap().next() != null)
        check(glob("//").unwrap().next() != null)
        // assume that the filesystem is not empty!
        check(glob("/*").unwrap().next() != null)
        win()
    }
}
