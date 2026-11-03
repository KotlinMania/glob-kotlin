# Immediate Actions - High-Value Files

Based on AST analysis, here are the concrete next steps.

## Summary

- **Files Present:** 1/1 (100.0%)
- **Function parity:** 32/55 matched (target 47) — 58.2%
- **Class/type parity:** 9/13 matched (target 19) — 69.2%
- **Combined symbol parity:** 41/68 matched (target 66) — 60.3%
- **Average inline-code cosine:** 0.15 (function body across 1 matched files)
- **Average documentation cosine:** 0.89 (doc text across 1 matched files)
- **Cheat-zeroed Files:** 0
- **Critical Issues:** 1 files with <0.60 function similarity
- **Needs Review:** 0 files with 0.60-0.84 function similarity
- **Excellent:** 0 files with >=0.85 function similarity

## Priority 1: Fix Incomplete High-Dependency Files

No incomplete high-dependency files detected.

## Priority 2: Port Missing High-Value Files

Critical missing files (>10 dependencies):

No missing high-value files detected.

## Detailed Work Items

Every matched file is listed below with function and type symbol parity.

### 1. lib

- **Target:** `glob.Lib`
- **Similarity:** 0.15
- **Dependents:** 0
- **Priority Score:** 276808.5
- **Functions:** 32/55 matched (target 47)
- **Missing functions:** `check_windows_verbatim`, `check_windows_verbatim`, `to_scope`, `to_scope`, `description`, `cause`, `fmt`, `from_dir_entry`, `into_path`, `deref`, `as_ref`, `description`, `fmt`, `fmt`, `from_str`, `matches_from`, `fill_todo`, `parse_char_specifiers`, `in_char_specifiers`, `chars_eq`, `test_iteration_errors`, `win`, `win`
- **Types:** 9/13 matched (target 19)
- **Missing types:** `Target`, `Item`, `Pattern`, `MatchOptions`
- **Tests:** 17/20 matched

## Success Criteria

For each file to be considered "complete":
- **Similarity ≥ 0.85** (Excellent threshold)
- All public APIs ported
- All tests ported
- Documentation ported
- port-lint header present

