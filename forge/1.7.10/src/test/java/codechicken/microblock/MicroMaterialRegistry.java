package codechicken.microblock;

import java.util.HashMap;
import java.util.Map;

/** Stands in for ForgeMultipart's registry: the one static method DiscordSync asks it, by reflection. */
public class MicroMaterialRegistry {
    public static final Map<String, BlockMicroMaterial> MATERIALS = new HashMap<String, BlockMicroMaterial>();

    public static BlockMicroMaterial getMaterial(String key) {
        return MATERIALS.get(key);
    }
}
