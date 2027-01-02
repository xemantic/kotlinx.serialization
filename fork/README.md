# Performance fork

This branch, `perf/integration`, is upstream `dev` with all the performance changes below. Each of them has a branch of its own, based on upstream `dev`
and independent of the others, so that it can be proposed upstream alone.

| Branch | Change |
|---|---|
| `perf/json-skip-elements` | Unknown elements are skipped without creating strings |
| `perf/json-plain-decimals` | Plain decimals are decoded without an intermediate string |
| `perf/json-expected-key-first` | A key is compared with the next expected property first |
| `perf/json-native-schema-cache` | Native: the cache of names belongs to the `Json` instance and is shared by all threads |
| `perf/json-native-writer` | Native: output is collected in a `CharArray`, strings are copied as a whole |
| `perf/json-naming-strategy-check` | The kind of a class is only looked at if there is a naming strategy |

## Rules

- A fix goes to its topic branch first, and from there to `perf/integration` by a merge. Only `fork/` and resolved conflicts are changed here directly.
- `fork/update.sh upstream dev` merges upstream into each topic, and all of them here. Published branches are never rebased.
- `fork/status.sh upstream dev fork` tells which topics lack upstream changes, are missing here, or aren't pushed.
- `git diff dev...perf/<topic>` is the change to propose. A topic that upstream has taken is deleted.
