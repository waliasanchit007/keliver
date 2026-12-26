#!/usr/bin/env python3
"""
keliver-app-components.py: what the scaffolders know about an app's OWN components (key 100).

MS4-32 slice 3 (docs/COMPOSE_GENERATOR_DESIGN.md 27 and 33.1). One implementation, called by every scaffolder
that must know whether an app has app components: keliver-new-publish-target.sh (the guest side: it names key 100
in the manifest) and the host scaffolders (keliver-new-production-host.sh, with and without --embed, and
keliver-new-ios-host.sh), which write the host side.

  keliver-app-components.py detect <app>
      exit 0 when the app has app components (a module applies dev.keliver.app-components, or an app lock
      keliver-app.lock.json sits in the app), 1 when it has none. Exit 0/1 only: it prints nothing.

  keliver-app-components.py guest <app>
      (the GUEST side, keliver-new-device-target.sh) prints one JSON object: the app root's protocol on the guest:
      rootPackage, rootName, factoryImport and factoryName (<rootPackage>.protocol.guest.<RootName>ProtocolWidgetSystemFactory)
      and guestProject (the Gradle project of the module applying dev.keliver.generator.protocol.guest with
      redwoodSchema { type = '<rootPackage>.<RootName>' }). Exit 0, or 3 with `ERROR <what to fix>` on stdout.

  keliver-app-components.py stage <kind> <app> <stage> <package> <templates-line-dir> <include-path> [--pickers] [--overlays] [--into-app]
      <kind>: android (the standalone host), embed (the Android library module) or ios (the iOS host framework).
      Rewrites the STAGED host (<stage>, the directory the scaffolder is about to move into place) for the app's
      components, and prints "ok <note>" lines (the first token of every line is `ok` or `ERROR`; exit 0 or 3):
        - KeliverLine.kt: the widget system is the app ROOT's (the app's generated <Root>WidgetSystem: core, the
          groups the root lists, and the app's group) and the host protocol is the root's;
        - HostFeatures.kt: generatedLevels() also declares key 100 (KeliverHostFeatures.compose(<the app's
          generated composeui ComposeApi>.KEY, .LEVEL));
        - two files beside them (AppComponentsGroup.kt, AppComponentsLevel.kt) from the line's
          app-components/ templates;
        - build.gradle: the app's composeui module and its root's host protocol module as dependencies, which the
          standalone host's settings.gradle takes from the APP's build (a composite build, `includeBuild`), the
          embed host's settings from the app's settings when the module sits in it (--into-app: project
          dependencies), and otherwise from the lines the scaffolder prints.
      The files change only here: an app with no components never reaches this command, so its host is byte for byte
      what the templates give.

  keliver-app-components.py bridges <kind> <app> <stage> <templates-line-dir> <host-to-app path> <keliver version> [--into-app]
      The app's own bridge modules (docs/BRIDGES_HOWTO.md): appends the line's bridges/*.gradle to the STAGED host's build
      files, which read "bridgeModules" of the app's keliver.portal.json at every build, so one line there wires a module into
      every host (and the editor), scaffolded or not yet. Run after `stage`: both take modules from the app's build, in one
      includeBuild. Modules the file already names are checked now. Prints as `stage` does; a bare `ok`: none named yet.
"""
import json
import os
import re
import sys

PLUGIN = 'dev.keliver.app-components'
SKIP = {'build', '.gradle', '.git', 'node_modules', '.idea', 'Pods'}
GROUPS = {
    # keliverGroups name -> (widget system parameter, the widget factory's host line)
    'core': 'KeliverComposeCore',
    'coil': 'KeliverComposeCoil',
    'material3pickers': 'KeliverComposeMaterial3Pickers',
    'material3overlays': 'KeliverComposeMaterial3Overlays',
}


GROUPS_BY_NAME = set(GROUPS)


class Refusal(Exception):
    pass


def walk(app):
    for root, dirs, files in os.walk(app):
        dirs[:] = sorted(d for d in dirs if d not in SKIP and not d.startswith('.keliver-publish-target'))
        for f in sorted(files):
            yield root, f


def is_build_file(f):
    return f.startswith('build.gradle') or f.endswith('.gradle.kts') or f.endswith('.gradle')


def read(path):
    try:
        return open(path, encoding='utf-8').read()
    except (OSError, UnicodeDecodeError):
        return ''


def has_components(app):
    """An app with app components keeps the group's lock beside the module that applies the plugin, and applies it."""
    if os.environ.get('KELIVER_APP_COMPONENTS_SELFTEST_CRASH'):
        raise RuntimeError('crash requested by the self-test')  # reaches main's handler: exit 2, never "none"
    for root, f in walk(app):
        if f == 'keliver-app.lock.json':
            return True
        # Comments are stripped: a comment naming the plugin is not an application of it (review of #437, L6).
        if is_build_file(f) and PLUGIN in strip_comments(read(os.path.join(root, f))):
            return True
    return False


def strip_comments(t):
    t = re.sub(r'/\*.*?\*/', ' ', t, flags=re.S)
    return re.sub(r'(?m)(^|\s)//.*$', r'\1', t)


def block(text, name):
    """The body of the first `name { ... }` in text (balanced braces), or None."""
    m = re.search(r'\b' + re.escape(name) + r'\s*\{', text)
    if not m:
        return None
    depth, i = 1, m.end()
    while i < len(text) and depth:
        depth += {'{': 1, '}': -1}.get(text[i], 0)
        i += 1
    return text[m.end():i - 1]


def string_of(body, key):
    m = re.search(r'\b' + re.escape(key) + r'\s*(?:=|\.set\()\s*[\x22\x27]([^\x22\x27]+)[\x22\x27]', body)
    return m.group(1) if m else None


def file_of(body, key):
    """(project path or None, path) of `key = file('p')` or the plugin KDoc's `key = project(':x').file('p')`; None if neither."""
    m = re.search(r'\b' + re.escape(key) + r'\s*(?:=|\.set\()\s*(?:project\(\s*[\x22\x27](:[^\x22\x27]+)[\x22\x27]\s*\)\s*\.)?'
                  r'file\(\s*[\x22\x27]([^\x22\x27]+)[\x22\x27]\s*\)', body)
    return (m.group(1), m.group(2)) if m else None


def groups_of(root_dsl):
    """The root's keliverGroups: a list of string literals (default core); present but unreadable is refused."""
    m = re.search(r'\bkeliverGroups\b', root_dsl)
    if not m:
        return ['core']
    rest = root_dsl[m.end():]
    o = re.match(r'\s*(?:=|\.set\(|\.addAll\()?\s*(?:listOf|setOf|arrayListOf|mutableListOf)?\s*([\[(])', rest)
    if not o:
        raise Refusal("root { keliverGroups } is present but is not a list of string literals this can read "
                      "(['core', 'coil'] or listOf('core', 'coil')): the host's widget system must list exactly the groups of the app's root.")
    open_, close_ = o.group(1), {'[': ']', '(': ')'}[o.group(1)]
    depth, i = 1, o.end()
    while i < len(rest) and depth:
        depth += 1 if rest[i] == open_ else (-1 if rest[i] == close_ else 0)
        i += 1
    content = rest[o.end():i - 1] if depth == 0 else None
    q = r'[\x22\x27][^\x22\x27]*[\x22\x27]'
    if content is None or re.sub(r'[\s,]', '', re.sub(q, '', content)) != '':
        raise Refusal("root { keliverGroups } holds something other than string literals (a variable, an interpolation, a call): "
                      "write the list out, because the host's widget system must list exactly the groups of the app's root.")
    items = [s[1:-1] for s in re.findall(q, content)]
    unknown = [s for s in items if s not in GROUPS_BY_NAME]
    if unknown or any('$' in s for s in items):
        raise Refusal("root { keliverGroups } names %s, which is not one of core, coil, material3pickers, material3overlays." % unknown)
    return items or ['core']


def module_of(src_dir):
    """<module>/src/<set>/kotlin -> <module> (as a path relative to the module that names it)."""
    i = src_dir.rfind('/src/')
    return src_dir[:i] if i >= 0 else None


def describe(app):
    """What the app's build says about its components, or a Refusal naming what to fix."""
    # The build file that holds the keliverAppComponents { block (the extension exists only where the plugin is applied, by its
    # id, a catalog alias or a convention plugin: the block is what this reads, not how the plugin got there).
    comp_dir, dsl = None, None
    for root, f in walk(app):
        if is_build_file(f):
            text = strip_comments(read(os.path.join(root, f)))
            if re.search(r'\bkeliverAppComponents\s*\{', text):
                comp_dir, dsl = root, block(text, 'keliverAppComponents')
                break
    if dsl is None:
        raise Refusal("no build file of this app holds a keliverAppComponents { } block this can read: the app has "
                      "components (a keliver-app.lock.json or the plugin %s), but the host's wiring is read from that block "
                      "(group, schemaPackage, schemaName, hostDir, root { packageName, name, schemaDir, keliverGroups }). "
                      "Write it in a build.gradle or build.gradle.kts of the module that applies the plugin "
                      "(docs/USAGE.md, App components)." % PLUGIN)
    root_dsl = block(dsl, 'root') or ''
    d = {
        'schemaPackage': string_of(dsl, 'schemaPackage'), 'schemaName': string_of(dsl, 'schemaName'),
        'hostDir': file_of(dsl, 'hostDir'),
        'rootPackage': string_of(root_dsl, 'packageName'), 'rootName': string_of(root_dsl, 'name'),
    }
    missing = [k for k, v in d.items() if not v]
    if missing:
        raise Refusal("%s's keliverAppComponents block names no value this can read for: %s (each is a string or a "
                      "file('...') / project(':x').file('...') literal)." % (os.path.relpath(comp_dir, app) if comp_dir != app else 'the app', ', '.join(missing)))
    # Every value is written into Kotlin: an interpolation (`$`) would fail only at compile time (review of #437, L1).
    for k in ('schemaPackage', 'schemaName', 'rootPackage', 'rootName'):
        if not re.fullmatch(r'[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*', d[k]):
            raise Refusal("keliverAppComponents %s = '%s' is not a plain Kotlin name (an interpolation or a value this cannot "
                          "read); write it out as a literal." % (k, d[k]))
    d['groups'] = groups_of(root_dsl)
    if 'core' not in d['groups']:
        d['groups'].insert(0, 'core')
    comp_rel = os.path.relpath(comp_dir, app)
    host_proj, host_path = d['hostDir']
    if host_proj:
        # The plugin KDoc's form: project(':x').file('src/commonMain/kotlin'): the module is that project.
        host_module = os.path.normpath(project_dir(app, host_proj))
        d['hostProjectGiven'] = host_proj
    else:
        if module_of(host_path) is None:
            raise Refusal("hostDir '%s' is not a module's src/<set>/kotlin directory." % host_path)
        host_module = os.path.normpath(os.path.join(comp_rel, module_of(host_path)))
    pkg_path = d['schemaPackage'].replace('.', '/')
    generated = os.path.join(app, host_module, 'src', 'commonMain', 'kotlin', pkg_path, 'composeui', 'Generated.kt')
    if not os.path.isfile(generated):
        raise Refusal("the app's components host module has no generated renderers (%s): run generateKeliverAppComponents "
                      "(plugin %s) and commit the result before scaffolding the host." % (os.path.relpath(generated, app), PLUGIN))
    # The root's host protocol module: the module whose redwoodSchema names the app's root.
    proto = None
    want = '%s.%s' % (d['rootPackage'], d['rootName'])
    for root, f in walk(app):
        if is_build_file(f):
            text = strip_comments(read(os.path.join(root, f)))
            # The protocol-host marker in either spelling: the plugin id, or a catalog alias (libs.plugins.….protocol.host).
            if re.search(r'dev\.keliver\.generator\.protocol\.host|protocol[.\-_]host', text):
                rs = block(text, 'redwoodSchema') or ''
                if string_of(rs, 'type') == want:
                    proto = os.path.relpath(root, app)
                    break
    if proto is None:
        raise Refusal("no module of this app applies the host protocol generator (dev.keliver.generator.protocol.host, by id or "
                      "catalog alias) with redwoodSchema { type = '%s' }: the host speaks the app root's protocol." % want)
    d['composeuiModule'] = host_module
    d['protocolModule'] = proto
    d['composeuiProject'] = d.get('hostProjectGiven') or project_path(app, host_module)
    d['protocolProject'] = project_path(app, proto)
    d['widgetNames'] = widget_names(comp_dir, d['schemaPackage'] + '.' + d['schemaName'])
    return d


def widget_names(comp_dir, schema_fqn):
    """{wire tag: the widget's name as the app author wrote it} from the app's two lock files (key * 1000000 + tag), for the host's
    debug log of a screen the recorder refuses. Empty when a lock is missing or unreadable: the log then carries the tag only."""
    def load(name):
        try:
            return json.loads(read(os.path.join(comp_dir, name)))
        except ValueError:
            return {}
    key = (load('keliver-app-root.lock.json').get('dependencies', {}).get(schema_fqn) or {}).get('tag')
    if not isinstance(key, int):
        return {}
    names = {}
    for spec, w in (load('keliver-app.lock.json').get('widgets') or {}).items():
        m = re.match(r'^[^/(]*/([A-Za-z_][A-Za-z0-9_]*)\(', spec)
        if m and isinstance(w.get('tag'), int):
            names[key * 1000000 + w['tag']] = m.group(1)
    return names


def guest_info(app):
    """The app root's protocol on the GUEST side (keliver-new-device-target.sh), or a Refusal naming what to fix."""
    dsl = None
    for root, f in walk(app):
        if is_build_file(f):
            text = strip_comments(read(os.path.join(root, f)))
            if re.search(r'\bkeliverAppComponents\s*\{', text):
                dsl = block(text, 'keliverAppComponents')
                break
    if dsl is None:
        raise Refusal("no build file of this app holds a keliverAppComponents { } block this can read: the app has "
                      "components, but the guest's protocol is read from the block's root { packageName, name } "
                      "(docs/USAGE.md, App components).")
    root_dsl = block(dsl, 'root') or ''
    pkg, name = string_of(root_dsl, 'packageName'), string_of(root_dsl, 'name')
    if not pkg or not name:
        raise Refusal("keliverAppComponents { root { } } names no readable packageName and name (each a string literal).")
    for k, v in (('packageName', pkg), ('name', name)):
        if not re.fullmatch(r'[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*', v):
            raise Refusal("keliverAppComponents root %s = '%s' is not a plain Kotlin name; write it out as a literal." % (k, v))
    want = '%s.%s' % (pkg, name)
    mod = None
    for root, f in walk(app):
        if is_build_file(f):
            text = strip_comments(read(os.path.join(root, f)))
            # The guest protocol marker in either spelling: the plugin id, or a catalog alias (libs.plugins.….protocol.guest).
            if re.search(r'dev\.keliver\.generator\.protocol\.guest|protocol[.\-_]guest', text):
                if string_of(block(text, 'redwoodSchema') or '', 'type') == want:
                    mod = os.path.relpath(root, app)
                    break
    if mod is None:
        raise Refusal("no module of this app applies the guest protocol generator (dev.keliver.generator.protocol.guest, by id or "
                      "catalog alias) with redwoodSchema { type = '%s' }: the guest speaks the app root's protocol." % want)
    return {'rootPackage': pkg, 'rootName': name,
            'factoryImport': '%s.protocol.guest.%sProtocolWidgetSystemFactory' % (pkg, name),
            'factoryName': '%sProtocolWidgetSystemFactory' % name,
            'guestProject': project_path(app, mod)}


def settings_mappings(app):
    """[(project path, directory)] from `project(':x').projectDir = file('dir')` lines of the app's settings."""
    out = []
    for name in ('settings.gradle', 'settings.gradle.kts'):
        t = strip_comments(read(os.path.join(app, name)))
        for m in re.finditer(r'project\(\s*[\x22\x27](:[^\x22\x27]+)[\x22\x27]\s*\)\.projectDir\s*=\s*file\(\s*[\x22\x27]([^\x22\x27]+)[\x22\x27]\s*\)', t):
            out.append((m.group(1), m.group(2)))
    return out


def project_dir(app, project):
    """The directory of a Gradle project: a projectDir mapping in the app's settings, else its path as directories."""
    for p, dirname in settings_mappings(app):
        if p == project:
            return dirname
    return project.strip(':').replace(':', os.sep)


def check_targets(app, module_dir, kind, what='components host module'):
    """M3 (review of #437): the app's composeui module must be consumable by the host: jvm() as well as the iOS targets for the
    iOS host (its shared source set compiles for the JVM too), a jvm() or Android target for an Android host. Refused only when
    the module's own build file has a kotlin { } block that lacks them: a module configured elsewhere (a convention plugin) is
    not guessed at."""
    for name in ('build.gradle', 'build.gradle.kts'):
        t = strip_comments(read(os.path.join(app, module_dir, name)))
        if not re.search(r'\bkotlin\s*\{', t):
            continue
        # A target is declared as a call or with a block (`jvm()`, `jvm { }`, `iosArm64 { }`).
        call = r'\s*[({]'
        jvm = re.search(r'\bjvm' + call, t) is not None
        android = re.search(r'\b(androidTarget|androidLibrary|android)' + call, t) is not None
        ios = re.search(r'\b(iosArm64|iosSimulatorArm64|iosX64|ios)' + call, t) is not None
        other = re.search(r'\b(js|wasmJs|wasmWasi|linuxX64|linuxArm64|macosArm64|macosX64|mingwX64|tvos\w*|watchos\w*)' + call, t) is not None
        if not (jvm or android or ios or other):
            # No target declared in this file (a kotlin { sourceSets { } } block only): a convention plugin declares them; not guessed at.
            continue
        if kind == 'ios' and what == 'bridge module':
            # The host takes it in iosMain alone (bridges/ios.gradle), which nothing compiles for the JVM.
            if ios:
                continue
            raise Refusal("the app's %s %s/%s declares targets but not iosArm64()/iosSimulatorArm64(), which the iOS host needs "
                          "from it. Add them explicitly (repeating a target a convention plugin declares is harmless), or take it "
                          "out of bridgeModules." % (what, module_dir, name))
        if kind == 'ios' and not (jvm and ios):
            raise Refusal("the app's %s %s/%s declares targets but not %s: the iOS host needs the iOS targets "
                          "AND jvm() from it (its shared source set also compiles for the JVM). Add them explicitly "
                          "(jvm() and iosArm64()/iosSimulatorArm64(); repeating a target a convention plugin declares is harmless), "
                          "or scaffold without it." % (what, module_dir, name, 'jvm()' if not jvm else 'iosArm64()/iosSimulatorArm64()'))
        if kind != 'ios' and not (jvm or android):
            raise Refusal("the app's %s %s/%s declares targets but neither jvm() nor an Android target: "
                          "the Android host has no variant of it to consume. Add jvm() explicitly (repeating a target a convention "
                          "plugin declares is harmless)." % (what, module_dir, name))


def project_path(app, module_dir):
    """The Gradle project path of a module directory: a projectDir mapping in the app's settings, else its directory path."""
    for name in ('settings.gradle', 'settings.gradle.kts'):
        t = read(os.path.join(app, name))
        for m in re.finditer(r'project\(\s*[\x22\x27](:[^\x22\x27]+)[\x22\x27]\s*\)\.projectDir\s*=\s*file\(\s*[\x22\x27]([^\x22\x27]+)[\x22\x27]\s*\)', t):
            if os.path.normpath(m.group(2)) == os.path.normpath(module_dir):
                return m.group(1)
    return ':' + module_dir.replace(os.sep, ':')


def must_replace(text, old, new, what):
    if text.count(old) != 1:
        raise Refusal("the line's host template changed under this scaffolder (%s: expected one occurrence of %r, found %d); "
                      "update keliver-app-components.py with it." % (what, old.strip().splitlines()[0], text.count(old)))
    return text.replace(old, new)


def stage(kind, app, stage_dir, package, templates, include_path, pickers, overlays, into_app):
    d = describe(app)
    check_targets(app, d['composeuiModule'], 'ios' if kind == 'ios' else 'android')
    pkg_path = package.replace('.', '/')
    if kind == 'ios':
        line_dir = os.path.join(stage_dir, 'src', 'iosMain', 'kotlin', pkg_path)
        level_dir = os.path.join(stage_dir, 'src', 'commonMain', 'kotlin', pkg_path)
    else:
        line_dir = level_dir = os.path.join(stage_dir, 'src', 'main', 'kotlin', pkg_path)
    root_pkg, root_name = d['rootPackage'], d['rootName']
    widget_pkg = root_pkg + '.widget'
    # The parameters of the generated <Root>WidgetSystem: the root's own factory, each Keliver group the root lists,
    # the app's group (the schema's name), and absentWidget.
    args, imports = [], []
    args.append('    %s = object : %s<@Composable (Modifier) -> Unit> {},' % (root_name, root_name + 'WidgetFactory'))
    args.append('    KeliverComposeCore = ComposeUiKeliverComposeCoreWidgetFactory(),')
    imports.append('import dev.keliver.compose.core.composeui.ComposeUiKeliverComposeCoreWidgetFactory')
    for g in d['groups']:
        if g == 'coil':
            args.append('    KeliverComposeCoil = ComposeUiKeliverComposeCoilWidgetFactory(imageLoader),')
            imports.append('import dev.keliver.compose.coil.composeui.ComposeUiKeliverComposeCoilWidgetFactory')
        elif g == 'material3pickers':
            args.append('    KeliverComposeMaterial3Pickers = pickersFactory(),')
        elif g == 'material3overlays':
            args.append('    KeliverComposeMaterial3Overlays = overlaysFactory(),')
    if 'material3pickers' not in d['groups'] and pickers:
        raise Refusal("--pickers: this app's root (%s.%s) lists no material3pickers group (keliverGroups), so its host cannot render it." % (root_pkg, root_name))
    if 'material3overlays' not in d['groups'] and overlays:
        raise Refusal("--overlays: this app's root (%s.%s) lists no material3overlays group (keliverGroups), so its host cannot render it." % (root_pkg, root_name))
    args.append('    %s = ComposeUi%sWidgetFactory(),' % (d['schemaName'], d['schemaName']))
    args.append('    absentWidget = ::AbsentWidget,')
    imports.append('import %s.composeui.ComposeUi%sWidgetFactory' % (d['schemaPackage'], d['schemaName']))
    imports.append('import %s.%sWidgetFactory' % (widget_pkg, root_name))
    imports.append('import %s.%sWidgetSystem' % (widget_pkg, root_name))
    imports.append('import %s.protocol.host.%sHostProtocol' % (root_pkg, root_name))
    subs = {
        'PACKAGE': package, 'APP_IMPORTS': '\n'.join(sorted(set(imports))), 'APP_ROOT_NAME': root_name,
        'APP_ROOT_ARGUMENTS': '\n'.join(args), 'APP_COMPOSEUI_PACKAGE': d['schemaPackage'] + '.composeui',
    }

    def template(name):
        s = read(os.path.join(templates, 'app-components', name))
        if not s:
            raise Refusal("these templates have no app-components/%s for this line (%s)." % (name, templates))
        for k, v in subs.items():
            s = s.replace('@@' + k + '@@', v)
        assert '@@' not in s, 'unsubstituted placeholder in ' + name
        return s

    def write(path, text):
        os.makedirs(os.path.dirname(path), exist_ok=True)
        open(path, 'w', encoding='utf-8').write(text)

    # KeliverLine.kt: the widget system and the protocol, the line's seam.
    kl = os.path.join(line_dir, 'KeliverLine.kt')
    t = read(kl)
    t = must_replace(t, "  return keliverComposeWidgetSystem(\n    coil = ComposeUiKeliverComposeCoilWidgetFactory(imageLoader),\n"
                        "    material3Pickers = pickersFactory(),\n    material3Overlays = overlaysFactory(),\n  )\n",
                     "  // MS4-32 slice 3: this app has app components (key 100): the widget system is the app root's (AppComponentsGroup.kt).\n"
                     "  return appRootWidgetSystem(imageLoader)\n", 'KeliverLine.kt widget system')
    t = must_replace(t, "internal val LINE_HOST_PROTOCOL_FACTORY = KeliverComposeHostProtocol.Factory\n",
                     "internal val LINE_HOST_PROTOCOL_FACTORY = %sHostProtocol.Factory\n" % root_name, 'KeliverLine.kt protocol')
    t = must_replace(t, "import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol\n",
                     "import %s.protocol.host.%sHostProtocol\n" % (root_pkg, root_name), 'KeliverLine.kt protocol import')
    t = must_replace(t, "import dev.keliver.compose.root.composeui.keliverComposeWidgetSystem\n", '', 'KeliverLine.kt widget system import')
    t = must_replace(t, "import dev.keliver.compose.coil.composeui.ComposeUiKeliverComposeCoilWidgetFactory\n", '', 'KeliverLine.kt coil import')
    t = must_replace(t, "internal fun appComponentNames(): Map<Int, String> = emptyMap()\n",
                     "internal fun appComponentNames(): Map<Int, String> = mapOf(%s)\n" %
                     ', '.join('%d to "%s"' % (tag, n) for tag, n in sorted(d['widgetNames'].items())), 'KeliverLine.kt app component names')
    write(kl, t)
    # HostFeatures.kt: the key-100 declaration beside the generated groups'.
    hf = os.path.join(level_dir, 'HostFeatures.kt')
    t = read(hf)
    t = must_replace(t, "      pickersLevels() +\n      overlaysLevels()\n",
                     "      pickersLevels() +\n      overlaysLevels() +\n      appComponentsLevels()\n", 'HostFeatures.kt generatedLevels')
    if 'coil' not in d['groups']:
        # The app's root lists no coil: its widget system renders none, so the host must not declare coil's level (a bundle
        # that needs it is then refused with compose-missing, instead of being admitted and drawing blank; review of #437, M1).
        t = must_replace(t, "      KeliverHostFeatures.compose(CoilApi.KEY, CoilApi.LEVEL) +\n", '', 'HostFeatures.kt coil level')
        t = must_replace(t, "import dev.keliver.compose.coil.composeui.api.ComposeApi as CoilApi\n", '', 'HostFeatures.kt coil import')
    write(hf, t)
    write(os.path.join(line_dir, 'AppComponentsGroup.kt'), template('AppComponentsGroup.kt'))
    write(os.path.join(level_dir, 'AppComponentsLevel.kt'), template('AppComponentsLevel.kt'))

    # Dependencies: by synthetic coordinates (no group or version of the app's is needed), taken from the app's build.
    mods = [('app-components-host', d['composeuiProject'], d['composeuiModule']),
            ('app-components-root-protocol', d['protocolProject'], d['protocolModule'])]
    notes = []
    bg = os.path.join(stage_dir, 'build.gradle')
    t = read(bg)

    def dep_lines(indent):
        if into_app:
            return ''.join("%simplementation project('%s')\n" % (indent, p) for _, p, _ in mods)
        return ''.join("%simplementation 'keliver-app:%s'\n" % (indent, n) for n, _, _ in mods)
    # Before portal-sql's line (once in a module's dependencies block; iOS: iosMain's).
    m = re.search(r"(?m)^([ \t]*)implementation 'dev\.keliver:portal-sql:[^']+'\n", t)
    if not m:
        raise Refusal("the host's build.gradle has no portal-sql line to anchor the app components' dependencies at.")
    t = t[:m.start()] + dep_lines(m.group(1)) + t[m.start():]
    if kind == 'ios':
        # The level file is common code: commonMain names the app's host module too (its generated constants).
        cm = re.search(r'(?ms)^([ \t]*)commonMain \{\n[ \t]*dependencies \{\n(.*?)^[ \t]*\}\n[ \t]*\}\n', t)
        if not cm:
            raise Refusal("the iOS host's build.gradle has no commonMain dependencies block (the 0.5 line writes one).")
        ind = cm.group(1) + '    '
        extra = ("%simplementation 'keliver-app:%s'\n" % (ind, mods[0][0]))
        t = t[:cm.end(2)] + extra + t[cm.end(2):]
    write(bg, t)
    sg = os.path.join(stage_dir, 'settings.gradle')
    subst = ''.join("    substitute module('keliver-app:%s') using project('%s')\n" % (n, p) for n, p, _ in mods)
    include = ("\n// MS4-32 slice 3: this app has app components (key 100). Its own modules come from the app's build as it builds them\n"
               "// (a composite build): the components' host renderers, and the app root's host protocol.\n"
               "includeBuild('%s') {\n  dependencySubstitution {\n%s  }\n}\n" % (include_path, subst))
    if kind == 'embed':
        if not into_app:
            notes.append("settings.gradle (YOUR app's, nothing of it was changed), add (the relative path needs the two "
                         "repositories checked out side by side, as they are here):" + include.replace('\n', '\n    '))
    else:
        write(sg, read(sg) + include)
        if kind == 'ios':
            notes.append("the app's components come from its build (%s): their host module needs the iOS targets this host builds for" % include_path)
    print('ok key 100: %s.%s, the app root %s.%s (groups: %s), modules %s and %s'
          % (d['schemaPackage'], d['schemaName'], root_pkg, root_name, ', '.join(d['groups']), d['composeuiProject'], d['protocolProject']))
    for n in notes:
        for line in n.splitlines():
            print('note ' + line)


def bridge_modules(app, kind):
    """keliver.portal.json's bridgeModules, each one checked: a module of the app's build, with a target this host can take."""
    try:
        named = json.loads(read(os.path.join(app, 'keliver.portal.json')) or '{}').get('bridgeModules') or []
    except (ValueError, AttributeError) as e:
        raise Refusal('keliver.portal.json does not parse (%s).' % e)
    if not isinstance(named, list) or not all(isinstance(m, str) and re.fullmatch(r'(:[A-Za-z0-9_.-]+)+', m) for m in named):
        raise Refusal("bridgeModules in keliver.portal.json is a list of Gradle project paths of your app's build, such as "
                      '[":bridge"].')
    settings = '\n'.join(strip_comments(read(os.path.join(app, n))) for n in ('settings.gradle', 'settings.gradle.kts'))
    for m in named:
        d = project_dir(app, m)
        if not any(os.path.isfile(os.path.join(app, d, n)) for n in ('build.gradle', 'build.gradle.kts')):
            raise Refusal("bridgeModules in keliver.portal.json names %s, but %s has no build.gradle(.kts): create that module "
                          "(docs/BRIDGES_HOWTO.md), or take it out of bridgeModules." % (m, d))
        if not re.search(r'[\x22\x27]:?' + re.escape(m[1:]) + r'[\x22\x27]', settings):
            raise Refusal("bridgeModules in keliver.portal.json names %s, but the app's settings.gradle does not include it: "
                          "add include '%s' there, or take it out of bridgeModules." % (m, m))
        check_targets(app, d, kind, 'bridge module')
    return named


def bridges(kind, app, stage_dir, templates, app_path, version, into_app):
    named = bridge_modules(app, 'ios' if kind == 'ios' else 'android')
    coordinate = '''"keliver-app:bridge${m.replace(':', '-')}"'''
    each = 'for (m in bridgeModules) substitute module(%s) using project(m)\n' % coordinate

    def snippet(name):
        s = read(os.path.join(templates, 'bridges', name))
        if not s:
            raise Refusal('these templates have no bridges/%s for this line (%s).' % (name, templates))
        s = s.replace('@@APP_PATH@@', app_path).replace('@@KELIVER_VERSION@@', version)
        s = s.replace('@@MODULE@@', 'project(m)' if into_app else coordinate)
        assert '@@' not in s, 'unsubstituted placeholder in ' + name
        return s

    bg = os.path.join(stage_dir, 'build.gradle')
    text = read(bg) + snippet(kind + '.gradle')
    open(bg, 'w', encoding='utf-8').write(text)
    print('ok' + (' ' + ', '.join(named) if named else ''))
    if kind != 'embed':
        sg = os.path.join(stage_dir, 'settings.gradle')
        t = read(sg)
        # The components' includeBuild, if there is one, takes the bridges too: Gradle includes a build once.
        head = '\n// MS4-32 slice 3: this app has app components'
        opening = "includeBuild('%s') {\n  dependencySubstitution {\n" % app_path
        if opening in t:
            t = must_replace(t, head, snippet('settings.gradle') + head, "settings.gradle's components")
            t = must_replace(t, opening, opening + '    ' + each, "settings.gradle's includeBuild")
        else:
            t += (snippet('settings.gradle') + 'if (bridgeModules) {\n' + "  includeBuild('%s') {\n" % app_path +
                  '    dependencySubstitution {\n      ' + each + '    }\n  }\n}\n')
        open(sg, 'w', encoding='utf-8').write(t)
    elif named and not into_app:
        print("note settings.gradle (YOUR app's, nothing of it was changed): it takes the bridge modules from the app's build. Add")
        print("note     (into the components' includeBuild above, if one is printed: Gradle includes a build once):")
        print("note     includeBuild('%s') {" % (app_path[3:] if app_path.startswith('../') else app_path))
        print('note       dependencySubstitution {')
        for m in named:
            print("note         substitute module('keliver-app:bridge%s') using project('%s')" % (m.replace(':', '-'), m))
        print('note       }')
        print('note     }')


def main(argv):
    # Exit 0 = components, 1 = none; anything else (a crash of any kind exits 2) is an error the scaffolders refuse on,
    # never "none".
    try:
        return run(argv)
    except Exception as e:  # noqa: BLE001
        print('ERROR keliver-app-components.py: %s: %s' % (type(e).__name__, e), file=sys.stderr)
        return 2


def run(argv):
    if len(argv) >= 3 and argv[1] == 'detect':
        return 0 if has_components(argv[2]) else 1
    if len(argv) >= 3 and argv[1] == 'guest':
        try:
            print(json.dumps(guest_info(argv[2])))
        except Refusal as e:
            print('ERROR %s' % e)
            return 3
        return 0
    if len(argv) >= 8 and argv[1] == 'stage':
        flags = argv[8:]
        try:
            stage(argv[2], argv[3], argv[4], argv[5], argv[6], argv[7],
                  '--pickers' in flags, '--overlays' in flags, '--into-app' in flags)
        except Refusal as e:
            print('ERROR %s' % e)
            return 3
        return 0
    if len(argv) >= 8 and argv[1] == 'bridges':
        try:
            bridges(argv[2], argv[3], argv[4], argv[5], argv[6], argv[7], '--into-app' in argv[8:])
        except Refusal as e:
            print('ERROR %s' % e)
            return 3
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == '__main__':
    sys.exit(main(sys.argv))
