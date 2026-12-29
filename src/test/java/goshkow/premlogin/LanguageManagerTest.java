package goshkow.premlogin;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LanguageManagerTest {
    private static final Pattern PLACEHOLDERS = Pattern.compile("\\{[^}]+}");

    @TempDir Path data;
    private final YamlConfiguration config = new YamlConfiguration();
    private LanguageManager languages;
    private Player player;

    @BeforeEach
    void setUp() {
        PremiumLoginPlugin plugin = mock(PremiumLoginPlugin.class);
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getDataFolder()).thenReturn(data.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getLogger("PremiumBridgeTest"));
        when(plugin.getResource(anyString())).thenAnswer(call -> resource(call.getArgument(0)));
        doAnswer(call -> {
            String name = call.getArgument(0);
            try (InputStream input = resource(name)) {
                Files.copy(input, data.resolve(name));
            }
            return null;
        }).when(plugin).saveResource(anyString(), eq(false));
        player = mock(Player.class);
        languages = new LanguageManager(plugin);
    }

    @Test
    void installsCompleteSimplifiedChineseAndKeepsAllPlaceholders() throws Exception {
        languages.initialize();
        YamlConfiguration english = read("en_US");
        YamlConfiguration chinese = read("zh_CN");
        assertEquals(english.getKeys(true), chinese.getKeys(true));
        for (String key : english.getKeys(true)) {
            if (english.isString(key)) {
                assertFalse(chinese.getString(key, "").isBlank(), key);
                assertEquals(tokens(english.getString(key)), tokens(chinese.getString(key)), key);
            }
        }
        for (String locale : Set.of("en_US", "ru_RU", "de_DE", "fr_FR", "pl_PL", "uk_UA", "es_ES", "it_IT", "zh_CN")) {
            assertTrue(read(locale).isString("update.available"), locale);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"zh_cn", "zh-CN", "ZH_cn", "zh"})
    void detectsClientLocaleAndRendersColoredButtons(String locale) {
        languages.initialize();
        when(player.getLocale()).thenReturn(locale);
        var yes = languages.component(player, "migration.prompt.button-yes");
        assertEquals("[是]", PlainTextComponentSerializer.plainText().serialize(yes));
        assertEquals(NamedTextColor.GREEN, yes.color());
        String message = languages.text(player, "command.usage", Map.of("label", "premauthbridge"));
        assertTrue(message.contains("PremiumBridge"));
        assertTrue(message.contains("用法：/premauthbridge reload"));
        assertFalse(message.contains("{"));
    }

    @Test
    void defaultAndUnknownLocalesUseConfiguredFallback() {
        languages.initialize();
        config.set("language.default", "zh-CN");
        when(player.getLocale()).thenReturn("xx_YY");
        assertTrue(languages.text(player, "command.reload-success", Map.of()).contains("配置已重新加载"));
        when(player.getLocale()).thenReturn("en_us");
        assertTrue(languages.text(player, "command.reload-success", Map.of()).contains("Configuration reloaded."));
        config.set("language.auto-detect-client-locale", false);
        assertTrue(languages.text(player, "command.reload-success", Map.of()).contains("配置已重新加载"));
        config.set("language.default", "xx_YY");
        assertTrue(languages.text("command.reload-success").contains("Configuration reloaded."));
    }

    @Test
    void upgradesCustomHyphenatedTranslationWithoutCreatingADuplicate() throws Exception {
        Path folder = Files.createDirectories(data.resolve("languages"));
        Path custom = folder.resolve("zh-CN.yml");
        String original = "# Local translation\r\ncommand:\r\n  reload-success: 已更新\r\nupdate:\r\n  sources: 自定义\r\n";
        Files.writeString(custom, original);
        languages.initialize();
        assertFalse(Files.exists(folder.resolve("zh_CN.yml")));
        String upgraded = Files.readString(custom);
        assertTrue(upgraded.startsWith(original));
        config.set("language.default", "zh_CN");
        assertEquals("已更新", languages.text("command.reload-success"));
        assertEquals("自定义", languages.text("update.sources"));
        assertTrue(languages.text("update.open-link").contains("打开发布页面"));
        assertTrue(languages.text("command.usage").contains("Usage"));
        languages.initialize();
        assertEquals(upgraded, Files.readString(custom));
        Files.writeString(custom, upgraded.replace("已更新", "已刷新"));
        languages.reload();
        assertEquals("已刷新", languages.text("command.reload-success"));
    }

    @Test
    void existingDefaultTranslationSurvivesUpgradeAndNewLocaleIsInstalled() throws Exception {
        Path folder = Files.createDirectories(data.resolve("languages"));
        Path english = folder.resolve("en_US.yml");
        String original = "# Keep this comment\ncommand:\n  reload-success: custom message\n";
        Files.writeString(english, original);
        languages.initialize();
        assertTrue(Files.readString(english).startsWith(original));
        assertEquals("custom message", languages.text("command.reload-success"));
        assertTrue(read("zh_CN").isString("premium.kick.protected-name"));
        assertTrue(languages.text("migration.prompt.button-yes").contains("[YES]"));
    }

    private YamlConfiguration read(String locale) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(data.resolve("languages/" + locale + ".yml").toFile());
        return yaml;
    }

    private static InputStream resource(String name) {
        InputStream input = LanguageManagerTest.class.getClassLoader().getResourceAsStream(name);
        assertNotNull(input, name);
        return input;
    }

    private static Set<String> tokens(String text) {
        return PLACEHOLDERS.matcher(text).results().map(MatchResult::group).collect(Collectors.toSet());
    }
}
