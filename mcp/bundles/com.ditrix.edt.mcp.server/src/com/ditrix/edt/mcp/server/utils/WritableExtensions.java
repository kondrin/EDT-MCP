// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.utils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;

import com.ditrix.edt.mcp.server.host.PluginContext;

/**
 * The one owner of which file types a caller may WRITE under an Allowed root. The user lists the
 * extensions in {@code Preferences > MCP Server > General} (or {@code EDT_MCP_WRITABLE_EXTENSIONS}
 * for a headless EDT); an empty list means nothing may be written, which is the safe direction for a
 * channel that was added for text files and must stay one.
 * <p>
 * {@link #NEVER} is a floor under that choice, not part of it. A folder the model can write into
 * must not become a folder something can be made to run, and one mistyped token in a settings field
 * is exactly how that happens; so an executable is refused whether or not the user listed it, and
 * listing it says so rather than being silently accepted.
 */
public final class WritableExtensions
{
    /** The launch override, for a headless EDT with no preference page. */
    public static final String ENV = "EDT_MCP_WRITABLE_EXTENSIONS";

    /** A token is one extension, optionally dotted: letters, digits, '+' and '_'. */
    private static final Pattern TOKEN = Pattern.compile("\\.?([\\p{L}\\p{N}_+-]{1,16})");

    /**
     * Never writable, listed or not: what an OS, a shell or a script host can be made to execute, and
     * the installer and shortcut forms that lead there. Data and source formats (including {@code xml}
     * and {@code properties}, which other tools of this server write) are not in it - the floor is
     * about running code, not about file types an agent has no reason to create.
     */
    static final Set<String> NEVER = Set.of(
        // Windows executables, libraries, installers and shortcuts.
        "exe", "dll", "ocx", "com", "bat", "cmd", "ntxt", "msi", "msp", "msu", "cpl", "msc", "pif",
        "scr", "lnk", "jar", "app", "apk", "deb", "rpm", "run", "bin", "hta",
        // Script hosts, on any platform.
        "vbs", "vbe", "js", "jse", "mjs", "ws", "wsh", "ps1", "psm1", "psd1", "sh", "bash", "zsh",
        "command", "tool", "ahk", "au3", "pl", "py", "pyc", "rb", "lua", "tcl",
        // PowerShell and MSHTA/WSH module forms.
        "msh", "msh1", "msh2", "mshxml", "msh1xml", "msh2xml", "msc2", "settingcontent-ms",
        // 1C: the compiled external-component forms load into the running process.
        "cfe", "dxz", "ebf", "ext1", "epf");

    /** Test seam for the launch override. */
    static UnaryOperator<String> environment = System::getenv;

    private WritableExtensions()
    {
    }

    /** A parsed setting: the extensions a write may use, and why the setting is unusable when it is. */
    public record Config(Set<String> extensions, List<String> problems)
    {
        /** @return whether this configuration lets a write through at all */
        public boolean usable()
        {
            return problems.isEmpty() && !extensions.isEmpty();
        }
    }

    /**
     * Parses a stored or launch value: {@code bsl, md, txt} or dotted, case-insensitive, blanks
     * ignored. A malformed token makes the whole value unusable - no list is better than a list the
     * user did not mean.
     *
     * @param stored the raw value, may be {@code null}
     * @return the configuration
     */
    public static Config parse(String stored)
    {
        if (stored == null || stored.isBlank())
        {
            return new Config(Set.of(), List.of());
        }
        List<String> problems = new ArrayList<>();
        Set<String> extensions = new LinkedHashSet<>();
        for (String item : stored.split("[,;]"))
        {
            String entry = item.strip();
            if (entry.isEmpty())
            {
                continue;
            }
            var matcher = TOKEN.matcher(entry);
            if (!matcher.matches())
            {
                problems.add("'" + entry + "' is not an extension");
                continue;
            }
            String name = matcher.group(1).toLowerCase(Locale.ROOT);
            if (NEVER.contains(name))
            {
                problems.add("'" + name + "' is a type this server never writes");
                continue;
            }
            extensions.add(name);
        }
        return problems.isEmpty() ? new Config(Set.copyOf(extensions), List.of())
            : new Config(Set.of(), List.copyOf(problems));
    }

    /**
     * The configuration in force: the launch override, else the preference. Never throws; an
     * unreadable setting means nothing may be written.
     *
     * @return the configuration
     */
    public static Config current()
    {
        try
        {
            String override = environment.apply(ENV);
            if (override != null && !override.isBlank())
            {
                return parse(override);
            }
            IEclipsePreferences node = InstanceScope.INSTANCE.getNode(PluginContext.PLUGIN_ID);
            return parse(node.get(ToolPreferences.PREF_WRITABLE_EXTENSIONS,
                ToolPreferences.DEFAULT_WRITABLE_EXTENSIONS));
        }
        catch (RuntimeException unavailable)
        {
            return new Config(Set.of(), List.of("The setting cannot be read"));
        }
    }

    /** The lowercase extension of a file name without its dot, or {@code null} when it has none. */
    public static String extensionOf(String fileName)
    {
        if (fileName == null)
        {
            return null;
        }
        String name = fileName.strip();
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1)
        {
            return null;
        }
        String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return TOKEN.matcher(extension).matches() ? extension : null;
    }

    public static String refusal(String fileName)
    {
        return refusalFor(fileName, current());
    }

    /**
     * Why a write of this file name is refused under one configuration, or {@code null} when it is
     * allowed. Split from {@link #refusal(String)} so the parse rules and the message rules can be
     * tested without a preference store or an environment.
     *
     * @param fileName the file name being written
     * @param config the configuration in force
     * @return the refusal, or {@code null}
     */
    public static String refusalFor(String fileName, Config config)
    {
        String extension = extensionOf(fileName);
        if (!config.problems().isEmpty())
        {
            // The stored problems are not echoed item by item: they quote what the user typed into
            // settings, and a refusal travels to the caller. The preference page shows the detail.
            return "Writable extensions is unusable as configured: an entry is not an extension, or"
                + " it names a type this server never writes. Ask the user to fix it in "
                + settingsPlace() + " (or " + ENV + " for a headless EDT); nothing was written.";
        }
        if (extension == null)
        {
            return "'" + fileName + "' has no extension. A written file must carry one, and that"
                + " extension must be listed in " + settingsPlace() + "; nothing was written.";
        }
        if (NEVER.contains(extension))
        {
            return "'" + fileName + "' is a file type this server never writes, even when it is"
                + " listed: it could be run. Ask the user to put such a file in place outside MCP;"
                + " nothing was written.";
        }
        if (config.extensions().isEmpty())
        {
            return "Writable extensions is empty, so no file can be written. Ask the user to list"
                + " the allowed extensions in " + settingsPlace() + ", as 'bsl, md, txt'; nothing"
                + " was written.";
        }
        if (!config.extensions().contains(extension))
        {
            return "I cannot write '" + fileName + "': '." + extension + "' is not among the Writable"
                + " extensions (" + String.join(", ", sorted(config)) + "). Ask the user to add it in"
                + " " + settingsPlace() + ", or choose a listed extension; nothing was written.";
        }
        return null;
    }

    /** The configured extensions in a stable order, for messages and schema descriptions. */
    public static List<String> sorted(Config config)
    {
        return config.extensions().stream().sorted().toList();
    }

    /** @return the settings label, for messages that point a user at it */
    public static String settingsPlace()
    {
        return "EDT Preferences > MCP Server > General (Writable extensions)";
    }
}
