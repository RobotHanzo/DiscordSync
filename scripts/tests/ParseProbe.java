import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Test helper of scripts/tests/test_icon_tools.py: runs the real recipes parser of the core module over every file of a
 * directory and prints "file TAB recipes kept TAB lines skipped" for each, so that the packaging script's validator can be
 * checked against it. InventoryRecipes.parse is package private, hence the reflection.
 *
 * <pre>
 * java -cp core/build/classes/java/main scripts/tests/ParseProbe.java DIRECTORY     (JDK 11 or newer)
 * </pre>
 */
public class ParseProbe {

    public static void main(String[] args) throws Exception {
        Class<?> recipes = Class.forName("dev.robothanzo.discordsync.core.item.InventoryRecipes");
        Class<?> logger = Class.forName("dev.robothanzo.discordsync.core.platform.PlatformLogger");
        Class<?> table = Class.forName("dev.robothanzo.discordsync.core.item.InventoryRecipes$Table");
        Method parse;
        try {
            parse = recipes.getDeclaredMethod("parse", String.class, logger);
        } catch (NoSuchMethodException e) {
            System.err.println("InventoryRecipes.parse(String, PlatformLogger) is gone or has another signature: "
                + "update scripts/tests/ParseProbe.java");
            System.exit(3);
            return;
        }
        Method size = table.getDeclaredMethod("size");
        Method skipped = table.getDeclaredMethod("skipped");
        parse.setAccessible(true);
        size.setAccessible(true);
        skipped.setAccessible(true);
        Object noLogging = logger.getField("NOOP").get(null);

        List<Path> files = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(Paths.get(args[0]))) {
            for (Path file : stream) {
                files.add(file);
            }
        }
        Collections.sort(files);
        for (Path file : files) {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            Object result = parse.invoke(null, text, noLogging);
            System.out.println(file.getFileName() + "\t" + size.invoke(result) + "\t" + skipped.invoke(result));
        }
    }
}
