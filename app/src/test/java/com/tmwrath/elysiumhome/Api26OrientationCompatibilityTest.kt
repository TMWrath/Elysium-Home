package com.tmwrath.elysiumhome

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Api26OrientationCompatibilityTest {
    @Test
    fun api26UsesAFullscreenWindowSoLauncherOrientationRequestsAreLegal() {
        val api26Styles = File("src/main/res/values-v26/styles.xml")

        assertTrue(
            "API 26 must override the translucent base theme before MainActivity requests orientation",
            api26Styles.exists() && api26Styles.readText().contains(
                "<item name=\"android:windowIsTranslucent\">false</item>"
            )
        )
    }
}
