// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.function.UnaryOperator;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.ditrix.edt.mcp.server.utils.WritableExtensions.Config;

/**
 * The rules of the Writable extensions setting: what the field means, what it can never mean, and
 * what a caller is told when a write is refused by it. The empty field is the load-bearing case:
 * clearing it is a decision to allow no writes, and every refusal has to say that in a form the
 * user can act on without naming a folder.
 */
public class WritableExtensionsTest
{
    private UnaryOperator<String> previousEnvironment;

    @Before
    public void setUp()
    {
        previousEnvironment = WritableExtensions.environment;
    }

    @After
    public void tearDown()
    {
        WritableExtensions.environment = previousEnvironment;
    }

    /** Pins the launch override, the way a headless EDT would carry it. */
    private static void launchWith(String value)
    {
        WritableExtensions.environment = key -> WritableExtensions.ENV.equals(key) ? value : null;
    }

    @Test
    public void theShippedDefaultLetsNothingBeWritten()
    {
        Config config = WritableExtensions.parse(ToolPreferences.DEFAULT_WRITABLE_EXTENSIONS);
        assertEquals(List.of(), config.problems());
        assertFalse("an unconfigured stand writes nothing", config.usable());
        assertTrue(WritableExtensions.refusalFor("Модуль.bsl", config).contains("is empty"));
    }

    @Test
    public void theFieldTheUserTypesBecomesTheWorkingList()
    {
        Config config = WritableExtensions.parse("bsl, md, txt, properties, json, xml, ini, csv");
        assertEquals(List.of(), config.problems());
        assertEquals(List.of("bsl", "csv", "ini", "json", "md", "properties", "txt", "xml"),
            WritableExtensions.sorted(config));
    }

    @Test
    public void aNameIsReadCaseInsensitiveWithOrWithoutItsDot()
    {
        for (String stored : new String[] { "BSL", "bsl", ".bsl", " bsl , md " })
        {
            Config config = WritableExtensions.parse(stored);
            assertEquals(stored, List.of(), config.problems());
            assertNull(stored, WritableExtensions.refusalFor("Модуль.BSL", config));
        }
    }

    @Test
    public void anEmptySettingAllowsNothingAndSaysWhy()
    {
        Config config = WritableExtensions.parse("");
        assertFalse("empty is not usable", config.usable());
        assertEquals(List.of(), config.problems());
        String refusal = WritableExtensions.refusalFor("Модуль.bsl", config);
        assertNotNull(refusal);
        assertTrue(refusal, refusal.contains("Writable extensions is empty"));
        assertTrue(refusal, refusal.contains("nothing was written"));
    }

    @Test
    public void aMissingExtensionIsRefusedAsItsOwnProblem()
    {
        Config config = WritableExtensions.parse("bsl, md");
        String refusal = WritableExtensions.refusalFor("Записки", config);
        assertNotNull(refusal);
        assertTrue(refusal, refusal.contains("has no extension"));
        assertTrue("the refusal must point at the setting too",
            refusal.contains("Writable extensions"));
    }

    @Test
    public void anUnlistedExtensionNamesTheOnesThatAreAllowed()
    {
        Config config = WritableExtensions.parse("bsl, md");
        String refusal = WritableExtensions.refusalFor("отчёт.xlsx", config);
        assertNotNull(refusal);
        assertTrue(refusal, refusal.contains("cannot write"));
        assertTrue(refusal, refusal.contains("bsl, md"));
    }

    @Test
    public void aMalformedTokenMakesTheWholeSettingUnusable()
    {
        for (String stored : new String[] { "bsl, ../exe", "bsl; md.txt", "bsl, \"md\"",
            "bsl, a/b", "bsl, <con>" })
        {
            Config config = WritableExtensions.parse(stored);
            assertFalse(stored, config.problems().isEmpty());
            assertFalse(stored, config.usable());
            String refusal = WritableExtensions.refusalFor("x.bsl", config);
            assertNotNull(stored, refusal);
            assertTrue(stored, refusal.contains("unusable"));
        }
    }

    @Test
    public void aTrailingSeparatorIsNotAMalformedToken()
    {
        // "bsl, " is what a user leaves after the last entry they typed; it must not brick the field.
        Config config = WritableExtensions.parse("bsl, ");
        assertEquals(List.of(), config.problems());
        assertEquals(List.of("bsl"), WritableExtensions.sorted(config));
    }

    @Test
    public void executablesAreRefusedEvenWhenTheUserListedThem()
    {
        for (String name : List.of("setup.bat", "run.ps1", "tool.exe", "start.cmd", "module.jar",
            "hook.dll", "path.lnk", "script.vbs", "installer.msi", "screen.scr", "panel.hta"))
        {
            String extension = WritableExtensions.extensionOf(name);
            assertTrue(name, WritableExtensions.NEVER.contains(extension));
            // Listed anyway: the floor still holds, and the refusal explains that it is a floor.
            String refusal = WritableExtensions.refusalFor(name,
                WritableExtensions.parse("bsl, md, " + extension));
            assertNotNull(name, refusal);
            assertTrue(name, refusal.contains("never writes"));
            assertTrue(name, refusal.contains("nothing was written"));
        }
    }

    @Test
    public void theLaunchOverrideWinsOverTheStoredSetting()
    {
        launchWith("md");
        assertNull(WritableExtensions.refusal("заметки.md"));
        assertNotNull(WritableExtensions.refusal("Модуль.bsl"));
    }

    @Test
    public void anUnusableOverrideRefusesEverything()
    {
        launchWith("bsl, ../evil");
        String refusal = WritableExtensions.refusal("Модуль.bsl");
        assertNotNull(refusal);
        assertTrue(refusal, refusal.contains("unusable"));
        assertTrue(refusal, refusal.contains(WritableExtensions.ENV));
    }

    @Test
    public void noRefusalEverNamesAFolder()
    {
        // Every branch, through the parse-level seam: the environment cannot pin an EMPTY setting,
        // because a blank override means "not set" and the stored value answers instead.
        List<Config> configs = List.of(WritableExtensions.parse(""),
            WritableExtensions.parse("bsl, ../evil"), WritableExtensions.parse("md"));
        for (Config config : configs)
        {
            for (String name : List.of("Модуль.bsl", "без-расширения", "x.exe", "y.txt"))
            {
                String refusal = WritableExtensions.refusalFor(name, config);
                assertNotNull(config + " " + name, refusal);
                assertFalse(config + " " + name, refusal.contains(System.getProperty("user.dir")));
                assertFalse("a problem quoted from the settings field must not reach the caller: "
                    + refusal, refusal.contains("evil"));
            }
        }
    }
}
