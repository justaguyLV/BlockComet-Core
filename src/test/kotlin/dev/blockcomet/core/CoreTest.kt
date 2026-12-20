package dev.blockcomet.core

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CoreTest {
    private fun res(n: String) = VersionParser.parse(javaClass.getResource("/$n")!!.readText())
    private val linux = Platform("linux", "x86_64")

    @Test fun osRulesFilterLibraries() {
        val v = res("modern.json")
        assertEquals(listOf("a:b"), Libraries.resolve(v, linux).map { it.key })
        assertTrue(Libraries.resolve(v, Platform("windows", "x86_64")).any { it.key == "w:only" })
    }

    @Test fun archRuleSelectsArm64Natives() {
        val v = res("modern.json")
        assertTrue(Libraries.resolve(v, Platform.ANDROID_ARM64).any { it.path.endsWith("natives-linux-arm64.jar") })
        assertFalse(Libraries.resolve(v, linux).any { it.path.contains("arm64") })
    }

    @Test fun featureArgsOnlyWhenEnabled() {
        val v = res("modern.json")
        fun cfg(w: Int?) = LaunchConfig("t", "/g", "/a", "12", "/n", width = w)
        assertFalse("--width" in LaunchBuilder.build(v, cfg(null), linux, "cp"))
        val cmd = LaunchBuilder.build(v, cfg(1280), linux, "cp")
        assertEquals("1280", cmd[cmd.indexOf("--width") + 1])
        assertEquals("net.minecraft.client.main.Main", cmd[cmd.indexOf("-cp") + 2])
        assertEquals("-Djava.library.path=/n", cmd[0])
    }

    @Test fun classpathEndsWithClientJar() {
        val cp = LaunchBuilder.classpath(res("modern.json"), linux, Path.of("/r/libraries"), Path.of("/r/c.jar"))
        assertEquals("/r/libraries/a/b/1/b-1.jar:/r/c.jar", cp)
    }

    @Test fun legacyArgsAndNatives() {
        val v = res("legacy.json")
        assertTrue(Libraries.resolve(v, linux).single().native)
        val cmd = LaunchBuilder.build(v, LaunchConfig("t", "/g", "/a", "1.8", "/n"), linux, "cp")
        assertEquals(listOf("-Djava.library.path=/n", "-cp", "cp", "net.minecraft.client.main.Main"), cmd.take(4))
        assertTrue(cmd.containsAll(listOf("--assetsDir", "/a")))
    }

    @Test fun loaderOverridesParentAndUsesMavenUrl() {
        val merged = res("loader.json").mergeParent(res("modern.json"))
        assertEquals("loader.Main", merged.mainClass)
        assertEquals("t-1.20", merged.jarId)
        val libs = Libraries.resolve(merged, linux)
        assertEquals("a/b/2/b-2.jar", libs.single().path)
        assertEquals("https://maven.example.com/a/b/2/b-2.jar", libs.single().url)
        assertTrue("-Dloader=1" in LaunchBuilder.build(merged, LaunchConfig("t", "/g", "/a", "12", "/n"), linux, "cp"))
    }

    @Test fun mavenPathWithClassifierAndExt() {
        assertEquals("g/h/art/1.0/art-1.0-nat.zip", Coord.parse("g.h:art:1.0:nat@zip").path)
    }
}
