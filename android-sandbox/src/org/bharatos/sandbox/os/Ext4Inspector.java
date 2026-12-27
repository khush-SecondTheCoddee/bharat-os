package org.bharatos.sandbox.os;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Pure-Java ext4 superblock parser (zero native deps, zero root).
 * Reads the 1024-byte boot sector offset and decodes key ext4 metadata fields.
 */
public final class Ext4Inspector {
    public static final int EXT4_SUPER_MAGIC = 0xEF53;

    public static final class SuperblockInfo {
        public final boolean validExt4;
        public final String magicHex;
        public final String label;
        public final long inodeCount;
        public final long blockCount;
        public final long freeBlockCount;
        public final int blockSizeBytes;
        public final long totalBytesFromSuperblock;
        public final String summary;

        public SuperblockInfo(boolean validExt4, String magicHex, String label, long inodeCount,
                              long blockCount, long freeBlockCount, int blockSizeBytes) {
            this.validExt4 = validExt4;
            this.magicHex = magicHex;
            this.label = label;
            this.inodeCount = inodeCount;
            this.blockCount = blockCount;
            this.freeBlockCount = freeBlockCount;
            this.blockSizeBytes = blockSizeBytes;
            this.totalBytesFromSuperblock = blockCount * (long) blockSizeBytes;
            if (validExt4) {
                this.summary = String.format(Locale.US,
                        "ext4 valid (magic=%s, label=%s, block=%dB, blocks=%d, free=%d, inodes=%d)",
                        magicHex, label.isEmpty() ? "<none>" : label,
                        blockSizeBytes, blockCount, freeBlockCount, inodeCount);
            } else {
                this.summary = "Not an ext4 image (magic=" + magicHex + ")";
            }
        }
    }

    private Ext4Inspector() {}

    public static SuperblockInfo inspectFile(File file) {
        try (FileInputStream fis = new FileInputStream(file)) {
            return inspectStream(fis);
        } catch (Exception e) {
            return new SuperblockInfo(false, "ERR", "", 0, 0, 0, 0);
        }
    }

    public static SuperblockInfo inspectStream(InputStream in) {
        try {
            long toSkip = 1024;
            while (toSkip > 0) {
                long s = in.skip(toSkip);
                if (s <= 0) {
                    int b = in.read();
                    if (b < 0) return new SuperblockInfo(false, "EOF", "", 0, 0, 0, 0);
                    toSkip--;
                } else {
                    toSkip -= s;
                }
            }
            byte[] sb = new byte[256];
            int off = 0;
            while (off < sb.length) {
                int r = in.read(sb, off, sb.length - off);
                if (r <= 0) break;
                off += r;
            }
            if (off < 0x88) {
                return new SuperblockInfo(false, "SHORT", "", 0, 0, 0, 0);
            }
            int magic = u16(sb, 0x38);
            String magicHex = String.format(Locale.US, "0x%04X", magic);
            if (magic != EXT4_SUPER_MAGIC) {
                return new SuperblockInfo(false, magicHex, "", 0, 0, 0, 0);
            }
            long inodes = u32(sb, 0x00);
            long blocks = u32(sb, 0x04);
            long freeBlocks = u32(sb, 0x0C);
            int logBlockSize = (int) u32(sb, 0x18);
            int blockSize = (logBlockSize >= 0 && logBlockSize <= 6) ? (1024 << logBlockSize) : 4096;

            int labelEnd = 0x78;
            while (labelEnd < 0x88 && sb[labelEnd] != 0) labelEnd++;
            String label = new String(sb, 0x78, labelEnd - 0x78, StandardCharsets.UTF_8).trim();
            return new SuperblockInfo(true, magicHex, label, inodes, blocks, freeBlocks, blockSize);
        } catch (Exception e) {
            return new SuperblockInfo(false, "ERR", "", 0, 0, 0, 0);
        }
    }

    private static int u16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static long u32(byte[] b, int off) {
        return (b[off] & 0xFFL)
                | ((b[off + 1] & 0xFFL) << 8)
                | ((b[off + 2] & 0xFFL) << 16)
                | ((b[off + 3] & 0xFFL) << 24);
    }
}
