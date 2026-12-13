#!/usr/bin/env python3
"""Static audit for the Kotlin sources.

This is not a compiler: it cannot replace `./gradlew :app:assembleDebug`. It
catches the two mistakes that a compiler catches *late* in this project (only
after a full Android build) but that a linter can catch instantly:

1. an `import com.ugse.studio.…` that names a symbol nobody declares  - a typo
   or a rename that the compiler would reject;
2. a call that passes a named argument the target does not declare - the most
   common way Compose screens break after a signature change.

Everything here is conservative: when a construct is ambiguous (generic
arguments, lambdas, operator conventions) the call site is skipped rather than
reported, so a clean run means "nothing obviously broken", not "compiles".

Usage:
    tools/audit_sources.py            # human report, exit 1 on findings
    tools/audit_sources.py --quiet    # only exit code
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/java/com/ugse/studio"

DECLARATION = re.compile(
    r"^[\t ]*(?:@\w+(?:\([^)]*\))?[\t ]*)*"
    r"(?:private |internal |public |protected |abstract |open |final |sealed |data |enum |value |"
    r"inline |suspend |operator |override )*"
    r"(class|object|interface|fun|val|var|typealias)[\t ]+([A-Za-z_]\w*)",
    re.M,
)
FUN_DEF = re.compile(
    r"\bfun[\t ]+(?:<[^>]*>[\t ]*)?(?:[A-Za-z_][\w.]*\.)?([A-Za-z_]\w*)[\t ]*\("
)
CLASS_DEF = re.compile(r"\b(?:class|interface)[\t ]+([A-Za-z_]\w*)[\t ]*(?:<[^>]*>)?[\t ]*(?:@\w+[\t ]*)*\(")


def strip_comments(text: str) -> str:
    """Removes block and line comments while preserving newlines (for line numbers)."""
    text = re.sub(r"/\*.*?\*/", lambda m: "\n" * m.group(0).count("\n"), text, flags=re.S)
    return re.sub(r"//[^\n]*", "", text)


def balanced(text: str, open_index: int) -> int:
    """Index just past the bracket matching the one at `open_index`.

    Kind-aware on purpose: a lambda such as `onValueChange: (Float) -> Unit`
    closes a paren inside an argument list, and a naive depth counter would end
    the call early and then mis-parse every following call in the file.
    """
    opener = text[open_index]
    closer = {"(": ")", "[": "]", "{": "}", "<": ">"}[opener]
    depth = 0
    i = open_index
    while i < len(text):
        ch = text[i]
        if ch == opener:
            depth += 1
        elif ch == closer:
            depth -= 1
            if depth == 0:
                return i + 1
        i += 1
    raise ValueError("unbalanced brackets")


def split_top_level(params: str) -> list:
    """Splits a parameter/argument list on commas that are not nested.

    Arrow types (`(Float) -> Unit`) must not be read as a closing angle bracket,
    so the `>` of `->` is ignored.
    """
    parts, depth, current = [], 0, ""
    previous = ""
    for ch in params:
        if ch in "([{<" and not (ch == "<" and previous == "-"):
            depth += 1
        elif ch in ")]}>" and not (ch == ">" and previous == "-"):
            depth = max(0, depth - 1)
        if ch == "," and depth == 0:
            parts.append(current)
            current = ""
        else:
            current += ch
        previous = ch
    parts.append(current)
    return [p for p in parts if p.strip()]


def class_parameter_names(block: str) -> set:
    """Constructor parameters of a class, including ones declared with no `val`."""
    names = set()
    for part in split_top_level(block):
        match = re.match(
            r"\s*(?:@\w+(?:\([^)]*\))?[\t ]*)*"
            r"(?:private |internal |public |protected |override )*"
            r"(?:vararg[\t ]+)?(?:val |var )?([A-Za-z_]\w*)[\t ]*(?::|,|$)",
            part,
        )
        if match:
            names.add(match.group(1))
    return names


def declared_params(block: str) -> set:
    """Parameter names declared in a function/constructor signature."""
    names = set()
    for part in split_top_level(block):
        match = re.match(
            r"\s*(?:@\w+(?:\([^)]*\))?[\t ]*)*"
            r"(?:private |internal |public |protected |override )*"
            r"(?:vararg[\t ]+)?(?:val |var )?([A-Za-z_]\w*)[\t ]*:",
            part,
        )
        if match:
            names.add(match.group(1))
    return names


# Symbols produced by the Android build (BuildConfig) or by the compiler (data
# class copy/serialisation) cannot be found by reading the sources.
GENERATED = {"BuildConfig"}


def collect(files):
    declared, signatures, package_of = set(GENERATED), {}, {}
    data_class_params = set()
    for path in files:
        raw = path.read_text()
        text = strip_comments(raw)
        package = re.search(r"^package[\t ]+([\w.]+)", text, re.M)
        package_of[path] = package.group(1) if package else ""
        for _, name in DECLARATION.findall(text):
            declared.add(name)
        for regex in (FUN_DEF, CLASS_DEF):
            for match in regex.finditer(text):
                name = match.group(1)
                declared.add(name)  # extension functions (`fun JsonObject.int()`) too
                try:
                    end = balanced(text, match.end() - 1)
                except ValueError:
                    continue
                block = text[match.end(): end - 1]
                params = (class_parameter_names(block) if regex is CLASS_DEF
                          else declared_params(block))
                signatures.setdefault(name, set()).update(params)
                if regex is CLASS_DEF:
                    data_class_params |= params
                    signatures.setdefault("copy@" + name, set()).update(params)
    # `copy(...)` is generated for every data class and accepts exactly the
    # primary-constructor parameters, so the union is a sound superset.
    signatures.setdefault("copy", set()).update(data_class_params)
    # Accessor properties (`get()`) and operator conventions are not callables
    # worth auditing; drop names that collide with language noise.
    return declared, signatures, package_of


def call_sites(text: str, name: str):
    """Yields (line, set_of_named_arguments, has_trailing_lambda)."""
    for match in re.finditer(r"(?<![\w.])" + re.escape(name) + r"[\t ]*\(", text):
        prefix = text[max(0, match.start() - 60): match.start()]
        if re.search(r"\bfun[\t ]+$", prefix):
            continue  # this is the declaration itself
        try:
            end = balanced(text, match.end() - 1)
        except ValueError:
            continue
        args = text[match.end(): end - 1]
        named = set()
        for part in split_top_level(args):
            arg = re.match(r"[\t ]*([A-Za-z_]\w*)[\t ]*=(?!=)", part)
            if arg:
                named.add(arg.group(1))
        after = text[end: end + 80].lstrip()
        yield text[: match.start()].count("\n") + 1, named, after.startswith("{")


def audit():
    files = sorted(SRC.rglob("*.kt"))
    declared, signatures, package_of = collect(files)
    findings = []

    for path in files:
        text = strip_comments(path.read_text())
        rel = path.relative_to(ROOT)

        # 1. imports that name something nobody declares
        for match in re.finditer(r"^import[\t ]+(com\.ugse\.studio\.[\w.]+)", text, re.M):
            full = match.group(1)
            name = full.rsplit(".", 1)[-1]
            if name in "*":
                continue
            if name not in declared:
                line = text[: match.start()].count("\n") + 1
                findings.append((rel, line, f"unresolved import '{full}'"))

        # 2. named arguments the target does not declare
        class_params = {k[5:]: v for k, v in signatures.items() if k.startswith("copy@")}
        for name, params in signatures.items():
            if name.startswith("copy@") or not params or name == "get":
                continue
            for line, named, _ in call_sites(text, name):
                if not named:
                    continue
                # A spread of parameters across overloads: only report when the
                # name is unknown to *every* declaration.
                if not named <= params:
                    unknown = named - params
                    # `copy` belongs to a specific data class: if any data class
                    # declares the argument, the receiver simply is not visible
                    # to this audit and the call is fine.
                    if name == "copy" and any(unknown <= p for p in class_params.values()):
                        continue
                    findings.append(
                        (rel, line, f"'{name}(...)' has no parameter(s): {', '.join(sorted(unknown))}")
                    )

    return findings


def main() -> int:
    quiet = "--quiet" in sys.argv
    findings = audit()
    if not quiet:
        for rel, line, message in findings:
            print(f"{rel}:{line}: {message}")
        total = len(list(SRC.rglob('*.kt')))
        print(f"\naudited {total} Kotlin files - {len(findings)} finding(s)")
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
