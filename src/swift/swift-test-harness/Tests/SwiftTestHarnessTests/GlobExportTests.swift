import Glob
import Testing

@Suite("Glob Swift Export Tests")
struct GlobExportTests {
    @Test("Pattern matching supports wildcards, character ranges, and recursive globs")
    func patternMatchingWorks() {
        let single = Pattern.Companion.shared.new(pattern: "c?t")
        #expect(single.asStr() == "c?t")
        #expect(single.matches(str: "cat"))
        #expect(!single.matches(str: "cart"))

        let range = Pattern.Companion.shared.new(pattern: "a[0-9]b")
        #expect(range.matches(str: "a7b"))
        #expect(!range.matches(str: "axb"))

        let recursive = Pattern.Companion.shared.new(pattern: "src/**/needle.txt")
        #expect(recursive.matches(str: "src/needle.txt"))
        #expect(recursive.matches(str: "src/a/b/needle.txt"))
        #expect(!recursive.matches(str: "src/a/b/other.txt"))
    }

    @Test("MatchOptions controls case sensitivity, literal separators, and leading dots")
    func matchOptionsSemantics() {
        let caseInsensitive = MatchOptions(
            caseSensitive: false,
            requireLiteralSeparator: false,
            requireLiteralLeadingDot: false
        )
        let alpha = Pattern.Companion.shared.new(pattern: "aBcDeF")
        #expect(alpha.matchesWith(str: "abcdef", options: caseInsensitive))
        #expect(!alpha.matches(str: "abcdef"))

        let strictSep = MatchOptions(
            caseSensitive: true,
            requireLiteralSeparator: true,
            requireLiteralLeadingDot: false
        )
        let slashPattern = Pattern.Companion.shared.new(pattern: "abc*def")
        #expect(!slashPattern.matchesWith(str: "abc/def", options: strictSep))
        #expect(slashPattern.matches(str: "abc/def"))

        let strictDot = MatchOptions(
            caseSensitive: true,
            requireLiteralSeparator: false,
            requireLiteralLeadingDot: true
        )
        let txtPattern = Pattern.Companion.shared.new(pattern: "*.txt")
        #expect(!txtPattern.matchesWith(str: ".secret.txt", options: strictDot))
        #expect(txtPattern.matches(str: ".secret.txt"))
    }

    @Test("Pattern.escape round-trips metacharacters and Pattern.default matches empty string")
    func escapeAndDefaultPattern() {
        let raw = "_[_]_?_*_!_"
        let escaped = Pattern.Companion.shared.escape(s: raw)
        #expect(escaped == "_[[]_[]]_[?]_[*]_!_")
        #expect(Pattern.Companion.shared.new(pattern: escaped).matches(str: raw))

        let empty = Pattern.Companion.shared.default()
        #expect(empty.asStr() == "")
        #expect(empty.matches(str: ""))
        #expect(!empty.matches(str: "a"))
    }
}
