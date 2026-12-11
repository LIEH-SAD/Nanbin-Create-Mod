package org.mtr.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.io.IOUtils;
import org.gradle.api.Project;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.logging.Level;
import java.util.logging.Logger;

public class BuildTools {
    public final String minecraftVersion;
    public final String loader;
    public final int javaLanguageVersion;
    private final Path path;
    private final Path sourcePath;
    private final Path outputPath;
    private final String version;
    private final String mtrVersion;
    private static final Logger LOGGER = Logger.getLogger(Logger.GLOBAL_LOGGER_NAME);

    public BuildTools(String minecraftVersion, String loader, String mtrVersion, Project project) throws IOException {
        this(minecraftVersion, loader, mtrVersion, project, project.getProjectDir());
    }

    public BuildTools(String minecraftVersion, String loader, String mtrVersion, Project project, File sourceRoot) throws IOException {
        this.minecraftVersion = minecraftVersion;
        this.loader = loader;
        this.path = project.getProjectDir().toPath();
        this.sourcePath = sourceRoot.toPath();
        this.outputPath = project.getRootProject().getLayout().getBuildDirectory().get().getAsFile().toPath();
        this.version = project.getVersion().toString();
        this.mtrVersion = mtrVersion;
        int majorVersion = Integer.parseInt(minecraftVersion.split("\\.")[1]);
        javaLanguageVersion = majorVersion <= 16 ? 8 : majorVersion == 17 ? 16 : 17;

        final Path accessWidenerPath = sourcePath.resolve("src/main/resources").resolve(loader.equals("fabric") ? "" : "META-INF");
        Files.createDirectories(accessWidenerPath);
        create(minecraftVersion, loader, accessWidenerPath.resolve(loader.equals("fabric") ? "msd.accesswidener" : "accesstransformer.cfg"));

        final Path mixinPath = sourcePath.resolve("src/main/java/top/mcmtr/mixin");
        Files.createDirectories(mixinPath);
    }

    public String getFabricVersion() {
        try {
            String fabricVersion = getJson("https://meta.fabricmc.net/v2/versions/loader/" + minecraftVersion).getAsJsonArray().get(0).getAsJsonObject().getAsJsonObject("loader").get("version").getAsString();
            System.out.println("Fabric loader version: " + fabricVersion);
            return fabricVersion;
        } catch (Exception e) {
            final String fallbackVersion = "0.19.3";
            System.out.println("Fabric loader version: " + fallbackVersion + " (fallback)");
            return fallbackVersion;
        }
    }

    public String getYarnVersion() {
        try {
            String yarnVersion = getJson("https://meta.fabricmc.net/v2/versions/yarn/" + minecraftVersion).getAsJsonArray().get(0).getAsJsonObject().get("version").getAsString();
            System.out.println("Yarn version: " + yarnVersion);
            return yarnVersion;
        } catch (Exception e) {
            final String fallbackVersion = "1.20.4+build.3";
            System.out.println("Yarn version: " + fallbackVersion + " (fallback)");
            return fallbackVersion;
        }
    }

    public String getFabricApiVersion() {
        try {
            final String fabricApiVersion = getModrinthVersion("fabric-api");
            System.out.println("Fabric API version: " + fabricApiVersion);
            return fabricApiVersion;
        } catch (Exception e) {
            final String fallbackVersion = "0.97.3+1.20.4";
            System.out.println("Fabric API version: " + fallbackVersion + " (fallback)");
            return fallbackVersion;
        }
    }

    public String getModMenuVersion() {
        if (minecraftVersion.equals("1.20.4")) {
            return "9.0.0"; // TODO latest version not working
        }
        try {
            final String modMenuVersion = getModrinthVersion("modmenu");
            System.out.println("ModMenu version: " + modMenuVersion);
            return modMenuVersion;
        } catch (Exception e) {
            // Modrinth 接口被限流/离线时用本地 Gradle 缓存里已有的版本，避免整次构建失败
            final String fallbackVersion;
            switch (minecraftVersion) {
                case "1.16.5": fallbackVersion = "1.16.23"; break;
                case "1.17.1": fallbackVersion = "2.0.17"; break;
                case "1.18.2": fallbackVersion = "3.2.5"; break;
                case "1.19.2": fallbackVersion = "4.2.0-beta.2"; break;
                case "1.19.4": fallbackVersion = "6.3.1"; break;
                default: fallbackVersion = "7.2.2"; break;
            }
            System.out.println("ModMenu version: " + fallbackVersion + " (fallback)");
            return fallbackVersion;
        }
    }

    /**
     * 从 Modrinth 查某个 mod 在当前 MC 版本 + fabric 加载器下的最新版本号。
     *
     * <p>以前这里用的是第三方库 org.mtr:Minecraft-Mod-API-Tools，那个 artifact 只存在于本地 libs/
     * （没进 git，也不在任何公开仓库），CI 上 buildSrc 直接编译失败，顺带把整条 CI 拖垮。
     * 现在改成直接调 Modrinth 的 v2 API，不再依赖那个库。</p>
     */
    private String getModrinthVersion(String projectId) {
        final String url = "https://api.modrinth.com/v2/project/" + projectId + "/version"
                + "?loaders=%5B%22fabric%22%5D"
                + "&game_versions=%5B%22" + minecraftVersion + "%22%5D";
        final JsonElement response = getJson(url);
        if (!response.isJsonArray() || response.getAsJsonArray().size() == 0) {
            throw new IllegalStateException("Modrinth 上没有 " + projectId + " 在 " + minecraftVersion + " 下的版本");
        }
        final JsonArray files = response.getAsJsonArray().get(0).getAsJsonObject().getAsJsonArray("files");
        final String fileName = files.get(0).getAsJsonObject().get("filename").getAsString();
        // 文件名形如 fabric-api-0.115.6+1.20.1.jar / modmenu-11.0.5.jar
        String version = fileName;
        if (version.endsWith(".jar")) {
            version = version.substring(0, version.length() - 4);
        }
        if (version.startsWith(projectId + "-")) {
            version = version.substring(projectId.length() + 1);
        }
        return version;
    }

    public String getFiltersVersion() {
        return "1.0.0+" + minecraftVersion;
    }

    public String getForgeVersion() {
        String forgeVersion = getJson("https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json").getAsJsonObject().getAsJsonObject("promos").get(minecraftVersion + "-latest").getAsString();
        System.out.println("Forge version: " + forgeVersion);
        return forgeVersion;
    }

    public void copyBuildFile() throws IOException {
        final Path directory = outputPath.resolve("release");
        Files.createDirectories(directory);
        Files.copy(path.resolve(String.format("build/libs/Nanbin-%s+%s+%s+mtr4.jar", version, minecraftVersion, loader)), directory.resolve(String.format("Nanbin-%s+%s+%s+mtr4.jar", version, minecraftVersion, loader)), StandardCopyOption.REPLACE_EXISTING);
    }

    private static JsonElement getJson(String url) {
        for (int i = 0; i < 5; i++) {
            try {
                return JsonParser.parseString(IOUtils.toString(new URL(url), StandardCharsets.UTF_8));
            } catch (Exception e) {
                logException(e);
            }
            try {
                Thread.sleep(1000);
            } catch (Exception e) {
                logException(e);
            }
        }

        return new JsonObject();
    }

    private static void logException(Exception e) {
        LOGGER.log(Level.INFO, e.getMessage(), e);
    }

    public static void create(String minecraftVersion, String loader, Path path) throws IOException {
        String content = null;
        switch (String.format("%s-%s", minecraftVersion, loader)) {
            case "1.16.5-fabric":
            case "1.17.1-fabric":
            case "1.18.2-fabric":
            case "1.19.2-fabric":
            case "1.19.4-fabric":
            case "1.20.1-fabric":
            case "1.20.4-fabric":
                content = "accessWidener v2 named";
                break;
            case "1.16.5-forge":
            case "1.17.1-forge":
            case "1.18.2-forge":
            case "1.19.2-forge":
            case "1.19.4-forge":
            case "1.20.1-forge":
            case "1.20.4-forge":
                content = "";
                break;
            default:
                break;
        }
        if (content != null) {
            Files.write(path, content.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        }
    }
}