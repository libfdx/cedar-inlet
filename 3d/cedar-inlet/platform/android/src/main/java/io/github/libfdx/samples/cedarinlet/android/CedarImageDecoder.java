package io.github.libfdx.samples.cedarinlet.android;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import io.github.libfdx.assets.loaders.image.ImageAssetLoader;
import io.github.libfdx.assets.loaders.image.ImageData;
import io.github.libfdx.assets.loaders.image.ImageDecoder;
import io.github.libfdx.core.concurrent.FdxFuture;

import java.nio.ByteBuffer;

/** Decode large materials at their mobile upload size, without full-size Java pixel arrays. */
final class CedarImageDecoder implements ImageDecoder {
    @Override
    public FdxFuture<ImageData> decodeAsync(String path, byte[] bytes) {
        if (!halfSize(path)) return ImageAssetLoader.decodeAsync(path, bytes);

        var options = new BitmapFactory.Options();
        options.inSampleSize = 2;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inPremultiplied = false;
        Bitmap image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (image == null) return FdxFuture.failed(new IllegalArgumentException("Cannot decode " + path));
        try {
            int width = image.getWidth(), height = image.getHeight();
            if (image.getConfig() != Bitmap.Config.ARGB_8888 || image.getRowBytes() != width * 4) {
                return FdxFuture.failed(new IllegalStateException("Expected packed RGBA8 for " + path));
            }
            ByteBuffer pixels = ByteBuffer.allocateDirect(width * height * 4);
            image.copyPixelsToBuffer(pixels);
            pixels.flip();
            return FdxFuture.completed(new ImageData(width, height, pixels));
        } finally {
            image.recycle();
        }
    }

    private static boolean halfSize(String path) {
        if (path == null) return false;
        return switch (path) {
            case "canoe/paddler.jpg", "structures/cedar.jpg", "terrain/alpine-meadow.jpg",
                    "terrain/basin.jpg", "terrain/moss-stones.jpg", "terrain/shore-materials.jpg",
                    // Keep the height channels aligned with the geology atlas.
                    "terrain/shore-geology.jpg", "terrain/surface-heights.png" -> true;
            default -> false;
        };
    }

}
