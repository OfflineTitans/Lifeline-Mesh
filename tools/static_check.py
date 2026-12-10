#!/usr/bin/env python3
"""Poor-man's Kotlin sanity checker. NOT a compiler.

It catches the most common reasons a hand-written Kotlin project fails to compile:
  * unbalanced braces / parentheses / brackets
  * project-class imports that point to nothing
  * capitalised types that are used but never imported/declared/defaulted
  * well-known library functions used without their import (Compose modifiers, flow operators ...)
  * `by` delegates without getValue/setValue imports
  * interface members that an implementing class forgot to `override` (MeshTransport, TransportListener, MessageStore, ...)
Run:  python3 tools/static_check.py
"""
import re, sys, glob, os

ROOT = os.path.join(os.path.dirname(__file__), '..')
files = sorted(glob.glob(os.path.join(ROOT, 'app/src/**/*.kt'), recursive=True))

KOTLIN_DEFAULT = set("""String Int Long Double Float Boolean Byte Short Char Unit Any Nothing Array ByteArray IntArray List MutableList Map MutableMap
Set MutableSet HashMap HashSet ArrayList LinkedHashMap Pair Triple Exception Throwable Error RuntimeException IllegalStateException
IllegalArgumentException NullPointerException Regex Result Comparable Comparator Iterable Collection Sequence Number Enum Annotation
CharSequence StringBuilder Lazy Function Suppress Volatile JvmStatic JvmField OptIn Deprecated Synchronized UByte ClosedRange IntRange
Thread Math System Override Charsets""".split())
JAVA_LANG = set("Object Class Runnable Process Void".split())

# names that need an import when used
NEED_IMPORT = {
 'padding':'androidx.compose.foundation.layout.padding','fillMaxWidth':'androidx.compose.foundation.layout.fillMaxWidth',
 'fillMaxSize':'androidx.compose.foundation.layout.fillMaxSize','size':'androidx.compose.foundation.layout.size',
 'height':'androidx.compose.foundation.layout.height','verticalScroll':'androidx.compose.foundation.verticalScroll',
 'clickable':'androidx.compose.foundation.clickable','rememberScrollState':'androidx.compose.foundation.rememberScrollState',
 'remember':'androidx.compose.runtime.remember','mutableStateOf':'androidx.compose.runtime.mutableStateOf',
 'collectAsStateWithLifecycle':'androidx.lifecycle.compose.collectAsStateWithLifecycle','stateIn':'kotlinx.coroutines.flow.stateIn',
 'launch':'kotlinx.coroutines.launch','delay':'kotlinx.coroutines.delay','await':'kotlinx.coroutines.tasks.await',
 'withContext':'kotlinx.coroutines.withContext','withLock':'kotlinx.coroutines.sync.withLock','asStateFlow':'kotlinx.coroutines.flow.asStateFlow',
 'viewModelScope':'androidx.lifecycle.viewModelScope','items':'androidx.compose.foundation.lazy.items',
 'produceState':'androidx.compose.runtime.produceState','mutableFloatStateOf':'androidx.compose.runtime.mutableFloatStateOf',
 'isActive':'kotlinx.coroutines.isActive','withTimeoutOrNull':'kotlinx.coroutines.withTimeoutOrNull',
 'rememberLauncherForActivityResult':'androidx.activity.compose.rememberLauncherForActivityResult',
 'stringResource':'androidx.compose.ui.res.stringResource','rememberNavController':'androidx.navigation.compose.rememberNavController',
 'currentBackStackEntryAsState':'androidx.navigation.compose.currentBackStackEntryAsState','composable':'androidx.navigation.compose.composable',
 'navArgument':'androidx.navigation.navArgument','runBlocking':'kotlinx.coroutines.runBlocking','AndroidView':'androidx.compose.ui.viewinterop.AndroidView',
}
# `update { }` on a MutableStateFlow needs kotlinx.coroutines.flow.update; handled separately (SettingsStore.update is a member)

def strip(code):
    pat = re.compile(r'''("""(?:.|\n)*?""")|("(?:\\.|[^"\\\n])*")|(\'(?:\\.|[^\'\\\n])\')|(/\*(?:.|\n)*?\*/)|(//[^\n]*)''')
    def rep(m):
        if m.group(1) or m.group(2): return '""'
        if m.group(3): return "''"
        return ' '
    return pat.sub(rep, code)

# ---- gather project declarations per package
decl = {}      # fqname -> kind
pkg_of = {}
src = {}
for f in files:
    t = open(f, encoding='utf-8').read(); src[f] = t
    pkg = re.search(r'^package\s+([\w.]+)', t, re.M).group(1); pkg_of[f] = pkg
    for m in re.finditer(r'^\s*(?:private |internal |public |abstract |open |data |enum |sealed |fun )*(class|object|interface)\s+(\w+)', strip(t), re.M):
        decl[pkg + '.' + m.group(2)] = m.group(1)
    for m in re.finditer(r'^(?:private |internal |public )?(?:suspend )?(?:fun|val|var)\s+(?:<[^>]*>\s*)?(?:[\w.<>?]+\.)?(\w+)', strip(t), re.M):
        decl[pkg + '.' + m.group(1)] = 'top'

errors = []
def err(f, msg): errors.append(f"{os.path.relpath(f, ROOT)}: {msg}")

for f in files:
    raw = src[f]; code = strip(raw); pkg = pkg_of[f]
    # 1 balance
    for o, c in ['{}', '()', '[]']:
        if code.count(o) != code.count(c): err(f, f"unbalanced {o}{c}: {code.count(o)} vs {code.count(c)}")
    imports = re.findall(r'^import\s+([\w.]+)(?:\s+as\s+(\w+))?', raw, re.M)
    imp_simple = {(a or n.split('.')[-1]): n for n, a in imports}
    # 2 project imports resolve
    for n, a in imports:
        if n.startswith('com.offlinetitans.lifeline.') and n not in decl and not n.endswith('.R'):
            err(f, f"import does not resolve to a declaration: {n}")
    # local + same-package declarations
    local = {m.group(2) for m in re.finditer(r'(class|object|interface|typealias)\s+(\w+)', code)} | set(re.findall(r'\b(?:val|var|fun)\s+([A-Z]\w*)', code))
    same_pkg = {k.rsplit('.', 1)[1] for k in decl if k.rsplit('.', 1)[0] == pkg}
    typeparams = set(re.findall(r'<\s*(\w+)\s*(?:[:,>])', code))
    enum_entries = set(re.findall(r'^\s{4,}([A-Z][A-Z0-9_]+)\s*[\(,;]', code, re.M)) | set(re.findall(r'\b([A-Z][A-Z0-9_]{2,})\b', code))
    body = re.sub(r'^(package|import)\s.*$', '', code, flags=re.M)
    used = set(re.findall(r'(?<![\w.])([A-Z][A-Za-z0-9]*)\b', body))
    # also capitalised after a dot are members (Foo.Bar) - only first segment must be imported
    for u in sorted(used):
        if u in imp_simple or u in local or u in same_pkg or u in KOTLIN_DEFAULT or u in JAVA_LANG or u in typeparams or u in enum_entries: continue
        # generated / platform names
        if u in ('R', 'BuildConfig', 'Manifest'): continue
        err(f, f"type/object `{u}` used but not imported or declared")
    # 3 function imports
    for name, fq in NEED_IMPORT.items():
        if name in ('await',): continue   # member of CompletableDeferred in the engine; Task.await import verified by hand
        if name == 'launch':
            if not re.search(r'(?:scope|Scope|CoroutineScope\([^)]*\))\.launch|(?<![\w.])launch\s*\{', body): continue
        if re.search(r'(?<![\w])' + re.escape(name) + r'\s*[({<]', body) or re.search(r'\bby\s+' + re.escape(name), body):
            if fq not in [n for n, _ in imports] and name not in local:
                # members with the same name are fine (e.g. fun items in a class): only flag when defined nowhere locally
                if not re.search(r'fun\s+' + re.escape(name) + r'\b', code):
                    err(f, f"`{name}` used without import {fq}")
    if re.search(r'\.update\s*\{', body) and 'kotlinx.coroutines.flow.update' not in [n for n, _ in imports] and 'SettingsStore' not in raw and 'fun update' not in code and 'Graph.settings.update' not in raw and 'settings.update' not in raw:
        err(f, "`.update {}` on a StateFlow needs import kotlinx.coroutines.flow.update")
    if re.search(r'\bby\s+(remember|produceState|vm\.\w+\.collectAs|\w+\.collectAs|\w+Flow\.collectAs|msgFlow|logFlow)', body) or re.search(r'\bby\s+\w', body):
        if 'androidx.compose.runtime.getValue' not in [n for n, _ in imports]: err(f, "`by` delegate used without import androidx.compose.runtime.getValue")
        if re.search(r'\bvar\s+\w+\s+by\b', body) and 'androidx.compose.runtime.setValue' not in [n for n, _ in imports]: err(f, "`var ... by` needs import androidx.compose.runtime.setValue")

# 4 interface implementation check
def members(iface_file, iface):
    t = strip(src[iface_file]); m = re.search(r'interface\s+' + iface + r'\s*\{(.*?)^\}', t, re.S | re.M)
    body = m.group(1) if m else ''
    out = re.findall(r'^\s*(?:suspend\s+)?fun\s+(\w+)', body, re.M) + re.findall(r'^\s*(?:val|var)\s+(\w+)', body, re.M)
    return set(out)
def find(name):
    for f in files:
        if re.search(r'interface\s+' + name + r'\b', strip(src[f])): return f
checks = [('MeshTransport', ['NearbyTransport', 'FakeTransport']), ('TransportListener', ['MeshEngine']), ('MessageStore', ['MessageRepository', 'InMemoryMessageStore']),
          ('Identity', ['CryptoManager', 'SoftIdentity']), ('LocationSource', ['LocationProvider', 'FixedLocation']), ('SettingsSource', ['SettingsStore', 'TestSettings'])]
for iface, impls in checks:
    ff = find(iface); mem = members(ff, iface)
    for impl in impls:
        for f in files:
            t = strip(src[f]); m = re.search(r'(?:class|object)\s+' + impl + r'\b[^{]*\{', t)
            if m:
                start = m.start(); chunk = t[start:]
                for mm in mem:
                    if not re.search(r'override\s+(?:suspend\s+)?(?:fun|val|var)\s+' + mm + r'\b', chunk) and not re.search(r'override\s+(?:val|var)\s+' + mm + r'\b', t):
                        # constructor-parameter overrides
                        if not re.search(r'override\s+va[lr]\s+' + mm + r'\b', t): err(f, f"{impl} does not override {iface}.{mm}")

if errors:
    print("FOUND", len(errors), "potential problems:"); [print(' -', e) for e in errors]; sys.exit(1)
print(f"static_check: {len(files)} Kotlin files, no problems found (this is NOT a compilation)")
