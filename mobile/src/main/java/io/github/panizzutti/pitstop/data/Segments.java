package io.github.panizzutti.pitstop.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Seven-segment display reader. No device or network dependencies. Finds connected LED segments at
 * several exposures, groups them by gap, and samples seven stroke positions in each resulting digit
 * box.
 */
public final class Segments {
  private Segments() {}

  public static final class NumberRow {
    public final String digits;
    public final int decimals;
    public final int y;
    public final int height;

    NumberRow(String digits, int decimals, int y, int height) {
      this.digits = digits;
      this.decimals = decimals;
      this.y = y;
      this.height = height;
    }

    public double value(int fallbackDecimals) {
      return Double.parseDouble(digits) / Math.pow(10, decimals < 0 ? fallbackDecimals : decimals);
    }

    @Override
    public String toString() {
      return digits + " / " + decimals + " @" + y;
    }
  }

  private static final class Box {
    int l, t, r, b, count;

    Box(int x, int y) {
      l = r = x;
      t = b = y;
    }

    void add(int x, int y) {
      l = Math.min(l, x);
      r = Math.max(r, x);
      t = Math.min(t, y);
      b = Math.max(b, y);
      count++;
    }

    void join(Box a) {
      l = Math.min(l, a.l);
      r = Math.max(r, a.r);
      t = Math.min(t, a.t);
      b = Math.max(b, a.b);
      count += a.count;
    }

    int w() {
      return r - l + 1;
    }

    int h() {
      return b - t + 1;
    }

    int cx() {
      return (r + l) / 2;
    }

    int cy() {
      return (t + b) / 2;
    }

    int shortSide() {
      return Math.min(w(), h());
    }

    int longSide() {
      return Math.max(w(), h());
    }

    int digit;
  }

  private static final int[] MASKS = {0x3f, 0x06, 0x5b, 0x4f, 0x66, 0x6d, 0x7d, 0x07, 0x7f, 0x6f};
  private static final double[] X = {.50, .87, .87, .50, .13, .13, .50};
  private static final double[] Y = {.07, .27, .73, .93, .73, .27, .50};

  private static int digit(Box a, byte[] grey, int w, int threshold, boolean inverse) {
    double ratio = a.w() / (double) a.h(), fill = a.count / (double) (a.w() * a.h());
    if (ratio < .067 || ratio > .87 || fill < .14) return -1;
    if (ratio < .27) return fill > .42 && fill < .966 ? 1 : -1;
    if (fill > .83) return -1;
    int mask = 0;
    for (int i = 0; i < 7; i++) {
      double dx = (i == 0 || i == 3 || i == 6) ? .18 : .097;
      double dy = dx > .1 ? .055 : .104;
      int n = 0, lit = 0;
      int x1 = a.l + (int) ((X[i] - dx) * (a.w() - 1)),
          x2 = a.l + (int) ((X[i] + dx) * (a.w() - 1));
      int y1 = a.t + (int) ((Y[i] - dy) * (a.h() - 1)),
          y2 = a.t + (int) ((Y[i] + dy) * (a.h() - 1));
      for (int y = y1; y <= y2; y++)
        for (int x = x1; x <= x2; x++) {
          int level = grey[y * w + x] & 255;
          if (inverse ? level < threshold : level >= threshold) lit++;
          n++;
        }
      if (lit > n * .43) mask |= 1 << i;
    }
    for (int i = 0; i < 10; i++) if (MASKS[i] == mask) return i;
    return -1;
  }

  private static List<Box> components(
      byte[] grey, int w, int h, int threshold, boolean inverse, byte[] flag, int[] queue) {
    for (int i = 0; i < grey.length; i++)
      flag[i] = (byte) ((((grey[i] & 255) < threshold) == inverse) ? 1 : 0);
    List<Box> components = new ArrayList<>();
    int min = Math.max(4, Math.min(w, h) / 240);
    for (int i = 0; i < flag.length; i++) {
      if (flag[i] == 0) continue;
      Box box = new Box(i % w, i / w);
      int size = 1;
      queue[0] = i;
      flag[i] = 0;
      for (int j = 0; j < size; j++) {
        int p = queue[j], x = p % w, y = p / w;
        box.add(x, y);
        for (int yy = Math.max(0, y - 1); yy <= Math.min(h - 1, y + 1); yy++) {
          int end = yy * w + Math.min(w - 1, x + 1);
          for (int pos = yy * w + Math.max(0, x - 1); pos <= end; pos++) {
            if (flag[pos] != 0) {
              queue[size++] = pos;
              flag[pos] = 0;
            }
          }
        }
      }
      if (box.count >= min
          && box.shortSide() >= 2
          && box.longSide() >= min
          && box.w() < w * .33
          && box.h() < h * .53
          && box.count > .10 * box.w() * box.h()) components.add(box);
    }
    components.sort(Comparator.comparingInt(a -> a.t));
    return components;
  }

  private static int root(int[] set, int j) {
    while (set[j] != j) {
      set[j] = set[set[j]];
      j = set[j];
    }
    return j;
  }

  private static List<NumberRow> read(
      byte[] grey, int w, int h, int threshold, boolean inverse, byte[] flags, int[] queue) {
    List<Box> marks = components(grey, w, h, threshold, inverse, flags, queue);
    List<Box> bars = new ArrayList<>(), dots = new ArrayList<>();
    for (Box m : marks) {
      // A decimal point must not connect the two adjacent digits.
      if (m.longSide() < 1.45 * m.shortSide() && m.count > m.w() * m.h() * .52) dots.add(m);
      else bars.add(m);
    }
    if (bars.size() > 4500 || dots.size() > 4500) return new ArrayList<>();
    int[] set = new int[bars.size()];
    for (int i = 0; i < set.length; i++) set[i] = i;
    for (int i = 0; i < bars.size(); i++) {
      Box a = bars.get(i);
      for (int j = i + 1; j < bars.size(); j++) {
        Box b = bars.get(j);
        if (b.t > a.b + Math.max(a.h() * .36, a.shortSide() * .58) + 2) break;
        int gap = Math.max(2, (int) Math.round(.54 * Math.min(a.shortSide(), b.shortSide())));
        // On some displays the two strokes of a one have a large central gap.
        if (a.h() > 2.7 * a.w() && b.h() > 2.7 * b.w() && Math.abs(a.cx() - b.cx()) <= .45 * a.w())
          gap = Math.max(gap, (int) Math.round(.34 * Math.min(a.h(), b.h())));
        if (b.t - a.b - 1 > gap || Math.max(a.l, b.l) - Math.min(a.r, b.r) - 1 > gap) continue;
        if (Math.max(a.longSide(), b.longSide()) > 3.1 * Math.min(a.longSide(), b.longSide()))
          continue;
        set[root(set, j)] = root(set, i);
      }
    }
    List<Box> nums = new ArrayList<>();
    for (int i = 0; i < set.length; i++)
      if (i != root(set, i)) bars.get(root(set, i)).join(bars.get(i));
    for (int i = 0; i < set.length; i++)
      if (i == set[i]) {
        Box a = bars.get(i);
        if (a.h() < Math.max(18, h / 70) || a.h() > h * .5) continue;
        a.digit = digit(a, grey, w, threshold, inverse);
        if (a.digit >= 0) nums.add(a);
      }
    nums.sort(Comparator.comparingInt(a -> a.l));
    Set<Box> used = new HashSet<>();
    List<NumberRow> out = new ArrayList<>();
    for (Box first : nums) {
      if (!used.add(first)) continue;
      StringBuilder sb = new StringBuilder().append(first.digit);
      int point = -1;
      Box prev = first;
      for (Box cur : nums) {
        // A one has no left strokes. Measure its wider optical gap against both digit heights.
        if (used.contains(cur)
            || cur.l <= prev.r
            || cur.l - prev.r > Math.max(prev.h(), cur.h()) * (cur.digit == 1 ? .88 : .72))
          continue;
        if (Math.abs(cur.cy() - prev.cy()) > prev.h() * .22
            || Math.abs(cur.h() - prev.h()) > prev.h() * .32) continue;
        if (cur.l - prev.r < prev.h() * .041) continue;
        for (Box dot : dots) {
          if (dot.cx() > prev.r - prev.h() * .035
              && dot.cx() < cur.l + cur.h() * .035
              && Math.abs(dot.cy() - (prev.b - prev.h() * .065))
                  < prev.h() * (prev.digit == 1 || prev.digit == 4 || prev.digit == 7 ? .16 : .11)
              && dot.h() >= prev.h() * .043
              && dot.h() <= prev.h() * .24) point = sb.length();
        }
        sb.append(cur.digit);
        used.add(cur);
        prev = cur;
      }
      if (sb.length() >= 2 && sb.length() <= 9)
        out.add(
            new NumberRow(
                sb.toString(), point == -1 ? -1 : sb.length() - point, first.cy(), first.h()));
    }
    out.sort(Comparator.comparingInt(a -> a.y));
    return out;
  }

  public static List<NumberRow> detect(int[] pixels, int w, int h, boolean darkDigits) {
    if (w <= 0 || h <= 0 || w * (long) h != pixels.length || pixels.length > 4200000)
      return new ArrayList<>();
    int[] queue = new int[pixels.length];
    byte[] grey = new byte[pixels.length], flag = new byte[pixels.length];
    for (int i = 0; i < pixels.length; i++) {
      int v = pixels[i];
      grey[i] = (byte) (((v >> 16 & 255) * 2 + (v >> 8 & 255) * 5 + (v & 255)) / 8);
    }
    List<NumberRow> all = new ArrayList<>();
    for (int t : (darkDigits ? new int[] {75, 110, 147} : new int[] {238, 214, 178, 132})) {
      for (NumberRow row : read(grey, w, h, t, darkDigits, flag, queue)) {
        boolean exists = false;
        for (NumberRow b : all) {
          if (Math.abs(b.y - row.y) < row.height * .3
              && b.digits.equals(row.digits)
              && b.decimals == row.decimals) {
            exists = true;
            break;
          }
        }
        if (!exists) all.add(row);
      }
    }
    return all;
  }

  /**
   * Return total, volume and price only if the three readings reconcile. Common pumps show cents,
   * hundredths of a litre and mills per litre.
   */
  public static double[] pump(List<NumberRow> rows) {
    if (rows.size() > 65) return null;
    double[] candidate = null;
    for (NumberRow a : rows)
      for (NumberRow b : rows)
        for (NumberRow c : rows) {
          if (b.y - a.y < .65 * Math.max(a.height, b.height)
              || c.y - b.y < .65 * Math.max(c.height, b.height)) continue;
          if (a.digits.length() < 3 || b.digits.length() < 3 || c.digits.length() < 3) continue;
          if (a.decimals != -1 && a.decimals != 2 || b.decimals > 3 || c.decimals > 4) continue;
          if (a.decimals < 0 && b.decimals < 0 && c.decimals < 0) continue;
          double price = c.value(3);
          if (price < .05 || price > 99.99) continue;
          for (int swap = 0; swap <= 1; swap++) {
            NumberRow volume = swap == 0 ? b : a;
            double total = (swap == 0 ? a : b).value(2), quantity = volume.value(2);
            // Some dispensers show tenths, not hundredths, of a litre. Preserve those
            // displayed digits when the rounding explains a small difference in cents.
            double margin = volume.decimals == 1 ? Math.min(.05, .005 + price * .05) : .01001;
            if (total < .1
                || total > 50000
                || quantity < .1
                || quantity > 5000
                || Math.abs(quantity * price - total) > margin) continue;
            if (candidate != null
                && (Math.abs(total - candidate[0]) > .001
                    || Math.abs(price - candidate[2]) > .0001)) return null;
            candidate = new double[] {total, quantity, price};
          }
        }
    return candidate;
  }
}
