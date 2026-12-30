(function (root) {
  "use strict";

  // Level M: data codewords, block count, parity bytes per block, alignment centers.
  const specs = [
    null,
    [16, 1, 10, []], [28, 1, 16, [6, 18]], [44, 1, 26, [6, 22]],
    [64, 2, 18, [6, 26]], [86, 2, 24, [6, 30]], [108, 4, 16, [6, 34]],
    [124, 4, 18, [6, 22, 38]], [154, 4, 22, [6, 24, 42]],
    [182, 5, 22, [6, 26, 46]], [216, 5, 26, [6, 28, 50]],
  ];

  function multiply(a, b) {
    let product = 0;
    while (b) {
      if (b & 1) product ^= a;
      a <<= 1;
      if (a & 256) a ^= 0x11d;
      b >>>= 1;
    }
    return product;
  }

  function generator(degree) {
    // Multiply by (x + alpha^i), highest coefficient first.
    const poly = [1];
    let alpha = 1;
    for (let i = 0; i < degree; i++) {
      poly.push(0);
      for (let j = i + 1; j > 0; j--) poly[j] ^= multiply(poly[j - 1], alpha);
      alpha = multiply(alpha, 2);
    }
    return poly;
  }

  function parity(block, poly) {
    const work = [...block, ...Array(poly.length - 1).fill(0)];
    for (let i = 0; i < block.length; i++) {
      const factor = work[i];
      for (let j = 0; j < poly.length; j++) work[i + j] ^= multiply(factor, poly[j]);
    }
    return work.slice(block.length);
  }

  function codewords(bytes, version) {
    const [capacity, count, degree] = specs[version];
    // Byte mode and length occupy 12 or 20 bits. Four terminator zeros
    // always fit and complete the final byte.
    const data = version < 10 ? [0x40 | (bytes.length >> 4)] : [0x40, bytes.length >> 4];
    let carry = bytes.length & 15;
    for (const byte of bytes) {
      data.push((carry << 4) | (byte >> 4));
      carry = byte & 15;
    }
    data.push(carry << 4);
    for (let i = 0; data.length < capacity; i++) data.push(i % 2 ? 0x11 : 0xec);

    const blocks = [];
    const short = Math.floor(capacity / count);
    let offset = 0;
    for (let i = 0; i < count; i++) {
      const length = short + Number(i >= count - capacity % count);
      blocks.push(data.slice(offset, offset + length));
      offset += length;
    }
    const poly = generator(degree);
    const result = [];
    for (const group of [blocks, blocks.map((b) => parity(b, poly))]) {
      for (let i = 0; i < group[count - 1].length; i++) {
        for (const block of group) if (i < block.length) result.push(block[i]);
      }
    }
    return result;
  }

  function bch(value, degree, divisor) {
    let remainder = value;
    for (let i = 0; i < degree; i++) {
      remainder <<= 1;
      if (remainder & (1 << degree)) remainder ^= divisor;
    }
    return (value << degree) | remainder;
  }

  function template(version) {
    const n = 17 + 4 * version;
    const grid = Array.from({ length: n }, () => Array(n).fill(null));
    function square(x, y, radius, dark) {
      for (let r = Math.max(0, y - radius); r <= Math.min(n - 1, y + radius); r++) {
        for (let c = Math.max(0, x - radius); c <= Math.min(n - 1, x + radius); c++) {
          grid[r][c] = dark(Math.max(Math.abs(x - c), Math.abs(y - r)));
        }
      }
    }
    for (const [x, y] of [[3, 3], [n - 4, 3], [3, n - 4]]) {
      square(x, y, 4, (d) => d !== 2 && d !== 4);
    }
    const centers = specs[version][3];
    for (const x of centers) for (const y of centers) {
      if (grid[y][x] === null) square(x, y, 2, (d) => d !== 1);
    }
    for (let i = 8; i < n - 8; i++) {
      grid[6][i] ??= i % 2 === 0;
      grid[i][6] ??= i % 2 === 0;
    }
    if (version >= 7) {
      const bits = bch(version, 12, 0x1f25);
      for (let i = 0; i < 18; i++) {
        const x = n - 11 + i % 3;
        const y = Math.floor(i / 3);
        grid[y][x] = grid[x][y] = Boolean(bits & (1 << i));
      }
    }
    return grid;
  }

  const masks = [
    (x, y) => (x + y) % 2,
    (x, y) => y % 2,
    (x) => x % 3,
    (x, y) => (x + y) % 3,
    (x, y) => (Math.floor(y / 2) + Math.floor(x / 3)) % 2,
    (x, y) => x * y % 2 + x * y % 3,
    (x, y) => (x * y % 2 + x * y % 3) % 2,
    (x, y) => ((x + y) % 2 + x * y % 3) % 2,
  ];

  function fill(base, words, mask) {
    const grid = base.map((row) => row.slice());
    const n = grid.length;
    const format = bch(mask, 10, 0x537) ^ 0x5412; // M has level bits 00.
    for (let i = 0; i < 15; i++) {
      const bit = Boolean(format & (1 << i));
      if (i < 8) grid[i < 6 ? i : i + 1][8] = grid[8][n - 1 - i] = bit;
      else grid[8][i === 8 ? 7 : 14 - i] = grid[n - 15 + i][8] = bit;
    }
    grid[n - 8][8] = true;

    let index = 0;
    let up = true;
    for (let right = n - 1; right > 0; right -= 2) {
      if (right === 6) right--;
      for (let row = 0; row < n; row++) {
        const y = up ? n - 1 - row : row;
        for (let x = right; x >= right - 1; x--) {
          if (grid[y][x] !== null) continue;
          const byte = words[index >> 3] ?? 0; // zero remainder bits
          const bit = Boolean(byte & (128 >> (index % 8)));
          grid[y][x] = bit !== (masks[mask](x, y) === 0);
          index++;
        }
      }
      up = !up;
    }
    return grid;
  }

  function linePenalty(line) {
    const runs = [0]; // light, dark, light, ...
    let score = 0;
    for (const bit of line) {
      if (bit !== Boolean((runs.length - 1) % 2)) runs.push(0);
      const length = ++runs[runs.length - 1];
      if (length >= 5) score += length === 5 ? 3 : 1;
    }
    // Include the surrounding light area only for finder-like patterns.
    if (runs.length % 2 === 0) runs.push(0);
    runs[0] += line.length;
    runs[runs.length - 1] += line.length;
    for (let i = 1; i + 5 < runs.length; i += 2) {
      const unit = runs[i];
      if (runs[i + 1] !== unit || runs[i + 2] !== 3 * unit ||
          runs[i + 3] !== unit || runs[i + 4] !== unit) continue;
      const left = runs[i - 1], right = runs[i + 5];
      if (left >= 4 * unit && right >= unit) score += 40;
      if (right >= 4 * unit && left >= unit) score += 40;
    }
    return score;
  }

  function penalty(grid) {
    const n = grid.length;
    let score = 0, dark = 0;
    for (let y = 0; y < n; y++) {
      score += linePenalty(grid[y]) + linePenalty(grid.map((row) => row[y]));
      for (let x = 0; x < n; x++) {
        const bit = grid[y][x];
        if (bit) dark++;
        if (x && y && bit === grid[y][x - 1] && bit === grid[y - 1][x]
            && bit === grid[y - 1][x - 1]) score += 3;
      }
    }
    return score + 10 * Math.floor(Math.abs(20 * dark - 10 * n * n) / (n * n));
  }

  function encode(text) {
    if (typeof text !== "string") throw new TypeError("Expected QR text");
    const bytes = new TextEncoder().encode(text);
    const version = specs.findIndex((spec, v) => spec && bytes.length <= spec[0] - (v < 10 ? 2 : 3));
    if (version < 0) throw new RangeError("QR M supports at most 213 UTF-8 bytes");
    const words = codewords(bytes, version);
    const base = template(version);
    let modules, best = Infinity;
    for (let i = 0; i < masks.length; i++) {
      const candidate = fill(base, words, i);
      const score = penalty(candidate);
      if (score < best) {
        best = score;
        modules = candidate;
      }
    }
    return { version, size: base.length, modules };
  }

  function toSvg(text, { margin = 2, dark = "#1F2842", light = "#FFFFFF" } = {}) {
    if (!Number.isSafeInteger(margin) || margin < 0
        || ![dark, light].every((s) => typeof s === "string" && /^(?:#[\da-f]{3,4}|#[\da-f]{6}|#[\da-f]{8}|[a-z]+)$/i.test(s))) {
      throw new TypeError("Invalid QR export options");
    }
    const { size, modules } = encode(text);
    const n = size + 2 * margin;
    let path = "";
    modules.forEach((row, y) => {
      for (let x = 0; x < size;) {
        if (!row[x]) { x++; continue; }
        const start = x;
        while (row[x]) x++;
        path += "M" + (start + margin) + " " + (y + margin) + "h" + (x - start) + "v1H" + (start + margin) + "z";
      }
    });
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + n + ' ' + n + '" shape-rendering="crispEdges">'
      + '<rect width="100%" height="100%" fill="' + light + '"/><path fill="' + dark + '" d="' + path + '"/></svg>';
  }

  root.QuickWakeQr = { encode, toSvg };
  if (typeof module !== "undefined") module.exports = root.QuickWakeQr;
})(globalThis);
