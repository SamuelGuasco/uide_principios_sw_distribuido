package ec.edu.uide.moviechallenge.udp.client;

import java.awt.image.BufferedImage;

/** Tamaños reales: imageBytes son JPEG; networkPayloadBytes son cargas JSON UDP recibidas. */
public record TransferResult(BufferedImage image, String format, int imageBytes, int uniqueFragments,
                             int expectedFragments, long elapsedMillis, long networkPayloadBytes, int attempts) { }
