package com.sihipz.rustin.parity;

import com.sihipz.rustin.nativebridge.RustinNative;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public final class ParityDiffCli {
	public static void main(String[] args) throws IOException {
		if (args.length < 2) {
			System.err.println("Usage: ParityDiffCli <baseline.png> <candidate.png> [diffOut.png] [channelTolerance=2] [maxExceedPct=0.5]");
			System.exit(2);
		}

		Path baselinePath = Path.of(args[0]);
		Path candidatePath = Path.of(args[1]);
		Path diffOutPath = (args.length >= 3 && !args[2].isBlank()) ? Path.of(args[2]) : null;
		int channelTolerance = args.length >= 4 ? Integer.parseInt(args[3]) : 2;
		double maxExceedPct = args.length >= 5 ? Double.parseDouble(args[4]) : 0.5;

		if (!RustinNative.tryLoad()) {
			System.err.println("Failed to load rustin_core native library: " + RustinNative.getLoadFailureReason());
			System.exit(2);
		}

		BufferedImage imgA = ImageIO.read(baselinePath.toFile());
		BufferedImage imgB = ImageIO.read(candidatePath.toFile());
		if (imgA == null || imgB == null) {
			System.err.println("Failed to decode baseline or candidate PNG.");
			System.exit(2);
		}
		if (imgA.getWidth() != imgB.getWidth() || imgA.getHeight() != imgB.getHeight()) {
			System.err.printf(
				Locale.ROOT,
				"FAIL: Dimension mismatch: baseline=%dx%d vs candidate=%dx%d%n",
				imgA.getWidth(), imgA.getHeight(), imgB.getWidth(), imgB.getHeight()
			);
			System.exit(1);
		}

		int width = imgA.getWidth();
		int height = imgA.getHeight();
		int pixelCount = width * height;
		int[] pixelsA = imgA.getRGB(0, 0, width, height, null, 0, width);
		int[] pixelsB = imgB.getRGB(0, 0, width, height, null, 0, width);

		long exceeding;
		long maxChannelDiff;
		long sumAbs;
		long sumSq;
		int[] diffPixels = diffOutPath != null ? new int[pixelCount] : null;

		try (Arena arena = Arena.ofConfined()) {
			MemorySegment segA = arena.allocate(ValueLayout.JAVA_INT, pixelCount);
			MemorySegment segB = arena.allocate(ValueLayout.JAVA_INT, pixelCount);
			MemorySegment segDiff = diffOutPath != null ? arena.allocate(ValueLayout.JAVA_INT, pixelCount) : null;
			MemorySegment segStats = arena.allocate(ValueLayout.JAVA_LONG, 4);

			MemorySegment.copy(pixelsA, 0, segA, ValueLayout.JAVA_INT, 0, pixelCount);
			MemorySegment.copy(pixelsB, 0, segB, ValueLayout.JAVA_INT, 0, pixelCount);

			boolean ok = RustinNative.diffRgba(segA, segB, segDiff, pixelCount, channelTolerance, segStats);
			if (!ok) {
				System.err.println("rustin_diff_rgba returned failure.");
				System.exit(2);
			}

			exceeding = segStats.getAtIndex(ValueLayout.JAVA_LONG, 0);
			maxChannelDiff = segStats.getAtIndex(ValueLayout.JAVA_LONG, 1);
			sumAbs = segStats.getAtIndex(ValueLayout.JAVA_LONG, 2);
			sumSq = segStats.getAtIndex(ValueLayout.JAVA_LONG, 3);

			if (diffPixels != null && segDiff != null) {
				MemorySegment.copy(segDiff, ValueLayout.JAVA_INT, 0, diffPixels, 0, pixelCount);
			}
		}

		if (diffOutPath != null && diffPixels != null) {
			if (diffOutPath.getParent() != null) {
				Files.createDirectories(diffOutPath.getParent());
			}
			BufferedImage outImg = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
			outImg.setRGB(0, 0, width, height, diffPixels, 0, width);
			ImageIO.write(outImg, "png", diffOutPath.toFile());
		}

		double exceedPct = (exceeding * 100.0) / pixelCount;
		double mae = sumAbs / (double) (pixelCount * 3L);
		double mse = sumSq / (double) (pixelCount * 3L);
		double rmse = Math.sqrt(mse);
		double psnr = mse == 0.0 ? Double.POSITIVE_INFINITY : 10.0 * Math.log10((255.0 * 255.0) / mse);
		boolean pass = exceedPct <= maxExceedPct;

		System.out.printf(
			Locale.ROOT,
			"%s | %dx%d | exceeding(>%d): %d (%.4f%%, limit %.4f%%) | maxDiff=%d | MAE=%.4f | RMSE=%.4f | PSNR=%.2f dB%n",
			pass ? "PASS" : "FAIL",
			width,
			height,
			channelTolerance,
			exceeding,
			exceedPct,
			maxExceedPct,
			maxChannelDiff,
			mae,
			rmse,
			psnr
		);

		if (!pass) {
			System.exit(1);
		}
	}
}
