from pathlib import Path
import re

app = Path("android/app")
main = app / "src/main"
kotlin_src = Path("android-native/SherpaVoicePlugin.kt")
dest = main / "kotlin/com/newway/businessmanager/SherpaVoicePlugin.kt"
dest.parent.mkdir(parents=True, exist_ok=True)
dest.write_text(kotlin_src.read_text(encoding="utf-8"), encoding="utf-8")

# Enable Kotlin compilation for the native Sherpa plugin in the generated project.
root_build = Path("android/build.gradle")
rb = root_build.read_text(encoding="utf-8")
if "kotlin-gradle-plugin" not in rb:
    if "dependencies {" in rb:
        rb = rb.replace("dependencies {", 'dependencies {\n        classpath "org.jetbrains.kotlin:kotlin-gradle-plugin:2.0.21"', 1)
    else:
        raise SystemExit("Root build.gradle has no buildscript dependencies block")
root_build.write_text(rb, encoding="utf-8")

gradle = app / "build.gradle"
g = gradle.read_text(encoding="utf-8")
if "org.jetbrains.kotlin.android" not in g:
    g = g.replace("apply plugin: 'com.android.application'", "apply plugin: 'com.android.application'\napply plugin: 'org.jetbrains.kotlin.android'", 1)
if "com.github.k2-fsa.sherpa-onnx:sherpa-onnx" not in g:
    if "dependencies {" not in g:
        raise SystemExit("app/build.gradle has no dependencies block")
    g = g.replace("dependencies {", "dependencies {\n    implementation 'com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.5'\n    implementation 'org.apache.commons:commons-compress:1.27.1'", 1)
gradle.write_text(g, encoding="utf-8")

settings = Path("android/settings.gradle")
s = settings.read_text(encoding="utf-8")
if "jitpack.io" not in s:
    block = re.search(r"dependencyResolutionManagement[\s\S]*?repositories\s*\{", s)
    if block:
        pos = block.end()
        s = s[:pos] + "\n            maven { url 'https://jitpack.io' }" + s[pos:]
    else:
        s += "\ndependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral(); maven { url 'https://jitpack.io' } } }\n"
settings.write_text(s, encoding="utf-8")

# Capacitor's app module declares a flatDir repository. Gradle's
# FAIL_ON_PROJECT_REPOS rejects it, so use project repositories for this
# generated project and explicitly declare all required remote repositories
# alongside Capacitor's local flatDir repository.
if "RepositoriesMode.FAIL_ON_PROJECT_REPOS" in s:
    s = s.replace("RepositoriesMode.FAIL_ON_PROJECT_REPOS", "RepositoriesMode.PREFER_PROJECT")
settings.write_text(s, encoding="utf-8")

app_gradle = Path("android/app/build.gradle")
ag = app_gradle.read_text(encoding="utf-8")
repo_block = re.search(r"repositories\s*\{", ag)
if not repo_block:
    ag = ag.replace("dependencies {", "repositories {\n    google()\n    mavenCentral()\n    maven { url 'https://jitpack.io' }\n}\n\ndependencies {", 1)
else:
    pos = repo_block.end()
    ag = ag[:pos] + "\n    google()\n    mavenCentral()\n    maven { url 'https://jitpack.io' }" + ag[pos:]
app_gradle.write_text(ag, encoding="utf-8")


# Capacitor's generated root build.gradle may add project-level Google/Maven
# repositories while settings.gradle enforces FAIL_ON_PROJECT_REPOS. Remove
# only the generated allprojects repositories block; settings.gradle is the
# single source of repositories and already contains Google, Maven Central,
# and JitPack.
root_gradle = Path("android/build.gradle")
if root_gradle.exists():
    lines = root_gradle.read_text(encoding="utf-8").splitlines(keepends=True)
    kept = []
    i = 0
    while i < len(lines):
        if lines[i].strip() == "allprojects {":
            depth = 0
            block = []
            j = i
            while j < len(lines):
                line = lines[j]
                block.append(line)
                depth += line.count("{") - line.count("}")
                j += 1
                if depth == 0:
                    break
            if any("repositories" in line for line in block):
                i = j
                continue
            kept.extend(block)
            i = j
            continue
        kept.append(lines[i])
        i += 1
    root_gradle.write_text("".join(kept), encoding="utf-8")


manifest = main / "AndroidManifest.xml"
m = manifest.read_text(encoding="utf-8")
if "android.permission.RECORD_AUDIO" not in m:
    m = m.replace("<application", '<uses-permission android:name="android.permission.RECORD_AUDIO" />\n    <application', 1)
if "android.intent.action.TTS_SERVICE" not in m:
    m = m.replace("<application", '<queries>\n        <intent>\n            <action android:name="android.intent.action.TTS_SERVICE" />\n        </intent>\n    </queries>\n    <application', 1)
manifest.write_text(m, encoding="utf-8")

activities = list((main / "java").rglob("MainActivity.java"))
if not activities:
    raise SystemExit("Capacitor MainActivity.java not found")
activity = activities[0]
a = activity.read_text(encoding="utf-8")
if "SherpaVoicePlugin" not in a:
    a = a.replace("import com.getcapacitor.BridgeActivity;", "import com.getcapacitor.BridgeActivity;\nimport com.newway.businessmanager.SherpaVoicePlugin;")
    a = a.replace("public class MainActivity extends BridgeActivity {", "public class MainActivity extends BridgeActivity {\n    @Override\n    public void onCreate(android.os.Bundle savedInstanceState) {\n        registerPlugin(SherpaVoicePlugin.class);\n        super.onCreate(savedInstanceState);\n    }")
activity.write_text(a, encoding="utf-8")
print("Sherpa offline ASR/TTS plugin installed into generated Android project")
