package dev.robothanzo.discordsync.core.assets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Several sources searched in order: the first one that has the file wins, like a stack of resource packs. */
public final class LayeredAssetSource implements AssetSource {

    private final List<AssetSource> layers;

    /** @param layers highest priority first */
    public LayeredAssetSource(List<? extends AssetSource> layers) {
        this.layers = Collections.unmodifiableList(new ArrayList<AssetSource>(layers));
    }

    @Override
    public Optional<byte[]> read(String path) {
        for (AssetSource layer : layers) {
            Optional<byte[]> found = layer.read(path);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<byte[]> read(String path, int limit) {
        for (AssetSource layer : layers) {
            Optional<byte[]> found = layer.read(path, limit);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }
}
