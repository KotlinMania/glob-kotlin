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

import io.github.kotlinmania.io.files.SystemFileSystem
import io.github.kotlinmania.io.files.SystemTemporaryDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import io.github.kotlinmania.io.files.Path as KxPath

/**
 * Tests in upstream lib.rs that require an actual host filesystem.
 *
 * Browsers do not possess a host filesystem and exclude these tests.
 */
class GlobFileSystemTest {
    private fun collectPaths(iter: Paths): List<String> {
        val out = mutableListOf<String>()
        while (iter.hasNext()) {
            when (val res = iter.next()) {
                is GlobResult.Ok -> out.add(res.path)
                is GlobResult.Err -> error("Unexpected glob error: ${res.error}")
            }
        }
        return out
    }

    private fun touch(path: String) {
        SystemFileSystem.sink(KxPath(path)).close()
    }

    private fun deleteTree(path: String) {
        val kx = KxPath(path)
        val md = SystemFileSystem.metadataOrNull(kx) ?: return
        if (md.isDirectory) {
            for (child in SystemFileSystem.list(kx)) {
                deleteTree(child.toString())
            }
        }
        SystemFileSystem.delete(kx, mustExist = false)
    }

    @Test
    fun testAbsolutePattern() {
        val rootMatches = collectPaths(glob("/"))
        assertEquals(listOf("/"), rootMatches)

        val topLevel = glob("/*")
        if (topLevel.hasNext()) {
            when (val first = topLevel.next()) {
                is GlobResult.Ok -> assertTrue(first.path.startsWith("/"))
                is GlobResult.Err -> assertEquals("/", first.error.path())
            }
        }
    }

    @Test
    fun testDirectoryTreeGlobbingAndOptions() {
        val tempRoot = SystemTemporaryDirectory.toString().replace('\\', '/')
        val base = pathJoin(tempRoot, "glob-kotlin-test-tree")
        deleteTree(base)
        try {
            val sub = pathJoin(base, "sub")
            val nested = pathJoin(sub, "nested")
            SystemFileSystem.createDirectories(KxPath(nested))

            val alphaTxt = pathJoin(base, "alpha.txt")
            val betaRs = pathJoin(base, "beta.rs")
            val dotHidden = pathJoin(base, ".hidden")
            val subTxt = pathJoin(sub, "gamma.txt")
            val nestedTxt = pathJoin(nested, "delta.txt")

            touch(alphaTxt)
            touch(betaRs)
            touch(dotHidden)
            touch(subTxt)
            touch(nestedTxt)

            // Wildcard extension match in alphabetical order
            assertEquals(listOf(alphaTxt), collectPaths(glob("$base/*.txt")))

            // Recursive wildcard match across subdirectories
            assertEquals(
                listOf(alphaTxt, subTxt, nestedTxt),
                collectPaths(glob("$base/**/*.txt")),
            )

            // Trailing slash restricts matches to directories only
            assertEquals(listOf(sub), collectPaths(glob("$base/*/")))

            // requireLiteralLeadingDot controls whether `*` matches dotfiles
            val allChildren = collectPaths(globWith("$base/*", MatchOptions(caseSensitive = true, requireLiteralLeadingDot = false)))
            assertEquals(listOf(dotHidden, alphaTxt, betaRs, sub), allChildren)

            val visibleChildren = collectPaths(globWith("$base/*", MatchOptions(caseSensitive = true, requireLiteralLeadingDot = true)))
            assertEquals(listOf(alphaTxt, betaRs, sub), visibleChildren)

            // Case-insensitive matching
            assertEquals(
                listOf(alphaTxt),
                collectPaths(globWith("$base/*.TXT", MatchOptions(caseSensitive = false))),
            )
        } finally {
            deleteTree(base)
        }
    }

    @Test
    fun testLotsOfFiles() {
        // touches files with deep pattern
        val iter = glob("/*/*/*/*")
        var count = 0
        while (iter.hasNext() && count < 64) {
            iter.next()
            count += 1
        }
    }
}
