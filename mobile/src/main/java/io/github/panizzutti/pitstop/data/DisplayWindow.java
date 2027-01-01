package io.github.panizzutti.pitstop.data;

/**
 * Find three short, right-aligned rows typical of a pump display. This supplies a second view to a
 * reader only. No numbers or confidences are derived from the location of a crop.
 */
public final class DisplayWindow {
  private final int width;
  private final int height;
  private final int[] edges;

  private DisplayWindow(int[] pixels, int w, int h) {
    width = w;
    height = h;
    edges = new int[(w + 1) * (h + 1)];
    for (int y = 0; y < h; y++) {
      int acc = 0;
      for (int x = 0; x < w; x++) {
        if (x > 1 && y > 1 && x < w - 2 && y < h - 2) {
          int i = y * w + x;
          int dx = Math.abs(luma(pixels[i + 2]) - luma(pixels[i - 2]));
          int dy = Math.abs(luma(pixels[i + w * 2]) - luma(pixels[i - w * 2]));
          if (Math.max(dx, dy) > 15) acc++;
        }
        edges[(y + 1) * (w + 1) + x + 1] = edges[y * (w + 1) + x + 1] + acc;
      }
    }
  }

  private static int luma(int p) {
    return (((p >>> 16) & 255) + 2 * ((p >>> 8) & 255) + (p & 255)) / 4;
  }

  private double density(int l, int t, int r, int b) {
    int w = width + 1;
    return (edges[b * w + r] + edges[t * w + l] - edges[t * w + r] - edges[b * w + l])
        / (double) ((r - l) * (b - t));
  }

  private int[] search() {
    double best = .135;
    int[] crop = null;
    for (int h = 12; h <= Math.min(height / 5, width / 5); h += (h + 3) / 4) {
      // Try a large total above the smaller volume and unit price. Allow for perspective.
      int a = h * 25 / 10, b = h * 17 / 10, small = h * 7 / 10, gap = h * 4 / 10;
      int offset = h * 17 / 10;
      int step = Math.max(2, h / 6);
      for (int y = gap; y + offset + 2 * small + gap < height; y += step) {
        for (int x = a + h; x + gap < width; x += step) {
          double top = density(x - a, y, x, y + h);
          if (top < .085) continue;
          int middle = y + offset;
          int bottom = middle + small + h / 8;
          if (bottom + small >= height) continue;
          double volume = density(x - b, middle, x, middle + small);
          double price = density(x - b, bottom, x, bottom + small);
          if (volume < .1 || price < .1) continue;
          double blank =
              (density(x - a - h, y, x - a, y + h)
                      + density(x - a, y + h, x, middle)
                      + density(x - b - h, middle, x - b, bottom + small)
                      + density(x - b, bottom + small, x, Math.min(height, bottom + small + gap))
                      + density(x - a, y - gap, x, y))
                  / 5;
          double weakest = Math.min(top, Math.min(volume, price));
          double score = (top + volume + price + weakest * 2) / 5 - 1.24 * blank;
          double far =
              Math.abs((x - a * .5) / width - .5) + Math.abs((y + h * 1.6) / height - .5) * .4;
          if (x + h * 2 >= width || y < h || bottom + small + h >= height) continue;
          double labels = density(x + gap, y, x + h * 15 / 10, bottom + small);
          double past = density(x - a - h, y, x - a, bottom + small);
          double parts =
              Math.min(density(x - a, y, x - a * 2 / 3, y + h), density(x - a / 3, y, x, y + h));
          double edge = density(x - h / 2, bottom, x, bottom + small);
          if (labels < .055 || labels > .365 || parts < .25 || edge < .16 || past > .21) continue;
          double avg = (top + volume + price) / 3;
          double uniform = Math.abs(top - avg) + Math.abs(volume - avg) + Math.abs(price - avg);
          double gapRatio = density(x - a, y + h, x, middle);
          double bar = density(x - b, bottom + small, x, bottom + small + gap);
          if (gapRatio > .32 || bar > .25) continue;
          // A printed paragraph or a single large number can have the same edges.
          // Look for a quiet margin and a narrow gap between the two lower rows.
          double valley = 1;
          for (int pos = middle + small - h / 6; pos <= bottom + h / 6; pos++)
            valley = Math.min(valley, density(x - b, pos, x, pos + 1));
          score =
              (score
                      + Math.min(1, parts) * .3
                      - uniform * .55
                      - labels * .35
                      - past * .35
                      - valley * .42)
                  * Math.max(.4, 1.0 - far * .75);
          if (score > best) {
            best = score;
            int left = Math.max(0, x - h * 6), right = Math.min(width, x + h * 3);
            int start = Math.max(0, y - h * 2), end = Math.min(height, bottom + small + h * 2);
            crop = new int[] {left, start, right - left, end - start};
          }
        }
      }
    }
    return crop;
  }

  public static int[] locate(int[] pixels, int w, int h) {
    if (w < 80 || h < 80 || (long) w * h != pixels.length || pixels.length > 4200000) return null;
    return new DisplayWindow(pixels, w, h).search();
  }
}
