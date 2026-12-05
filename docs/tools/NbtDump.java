import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * 极小 MCA + NBT 读取工具：打印指定坐标方块实体的 NBT（用于核对 crt_sign_layout）。
 * 仅用 JDK，不依赖 MC / 构建产物。用法：java NbtDump.java <regionDir> <x> <y> <z>
 */
public final class NbtDump {

	public static void main(String[] args) throws Exception {
		final Path regionDir = Path.of(args[0]);
		final boolean scan = args.length > 1 && "scan".equals(args[1]);
		final int tx = scan ? (args.length > 2 ? Integer.parseInt(args[2]) : 0) : Integer.parseInt(args[1]);
		final int ty = scan ? (args.length > 3 ? Integer.parseInt(args[3]) : 0) : Integer.parseInt(args[2]);
		final int tz = scan ? (args.length > 4 ? Integer.parseInt(args[4]) : 0) : Integer.parseInt(args[3]);
		final int cx = tx >> 4;
		final int cz = tz >> 4;
		final Path rf = regionDir.resolve("r." + (cx >> 5) + "." + (cz >> 5) + ".mca");
		System.out.println("region=" + rf + " chunk=" + cx + "," + cz);
		if (!Files.exists(rf)) {
			System.out.println("region file missing");
			return;
		}
		try (RandomAccessFile raf = new RandomAccessFile(rf.toFile(), "r")) {
			final int rx = cx & 31;
			final int rz = cz & 31;
			raf.seek(4L * (rx + rz * 32));
			final int header = raf.readInt();
			final int sector = header >>> 8;
			if (sector == 0) {
				System.out.println("chunk not generated");
				return;
			}
			raf.seek((long) sector * 4096L);
			final int length = raf.readInt();
			final int compression = raf.read();
			final byte[] payload = new byte[length - 1];
			raf.readFully(payload);
			final InputStream raw = compression == 1 ? new GZIPInputStream(new ByteArrayInputStream(payload))
					: compression == 2 ? new InflaterInputStream(new ByteArrayInputStream(payload))
					: new ByteArrayInputStream(payload);
			final DataInputStream in = new DataInputStream(new BufferedInputStream(raw));
			final int rootType = in.readUnsignedByte();
			final String rootName = readString(in);
			final Object root = readPayload(in, rootType);
			System.out.println("root type=" + rootType + " name='" + rootName + "' keys=" + ((Map<?, ?>) root).keySet());
			final Object scanList = ((Map<?, ?>) root).get("block_entities");
			if (scan && scanList instanceof List<?> all) {
				for (final Object scanElement : all) {
					if (!(scanElement instanceof Map<?, ?> be)) {
						continue;
					}
					if (be.get("id") instanceof String sid && sid.contains("crt_railway_sign_wall")) {
						final Object layout = be.get("crt_sign_layout");
						System.out.println("be " + be.get("x") + "," + be.get("y") + "," + be.get("z")
								+ " id0='" + be.get("wall_sign_id_0") + "' id1='" + be.get("wall_sign_id_1") + "'"
								+ " legacy='" + be.get("wall_sign_id") + "'"
								+ " layoutLen=" + (layout instanceof String ls ? ls.length() : -1));
					}
				}
				return;
			}
			Object beList = scanList;
			if (beList == null) {
				final Object level = ((Map<?, ?>) root).get("Level");
				if (level instanceof Map<?, ?> levelMap) {
					beList = levelMap.get("TileEntities");
				}
			}
			if (!(beList instanceof List<?> list)) {
				System.out.println("no block_entities list");
				return;
			}
			int found = 0;
			for (final Object element : list) {
				if (!(element instanceof Map<?, ?> be)) {
					continue;
				}
				if (asInt(be.get("x")) == tx && asInt(be.get("y")) == ty && asInt(be.get("z")) == tz) {
					found++;
					System.out.println("=== block entity at " + tx + "," + ty + "," + tz + " ===");
					for (final Map.Entry<?, ?> entry : be.entrySet()) {
						final Object value = entry.getValue();
						if ("crt_sign_layout".equals(entry.getKey())) {
							System.out.println("crt_sign_layout = " + value);
							if (args.length > 4) {
								Files.writeString(Path.of(args[4]), String.valueOf(value), java.nio.charset.StandardCharsets.UTF_8);
								System.out.println("wrote layout json -> " + args[4]);
							}
						} else if (value instanceof String || value instanceof Number || value instanceof Boolean) {
							System.out.println(entry.getKey() + " = " + value);
						} else {
							System.out.println(entry.getKey() + " = <" + value.getClass().getSimpleName() + ">");
						}
					}
				}
			}
			System.out.println("matched block entities: " + found);
		}
	}

	private static int asInt(Object value) {
		return value instanceof Number number ? number.intValue() : Integer.MIN_VALUE;
	}

	private static String readString(DataInputStream in) throws IOException {
		final int length = in.readUnsignedShort();
		final byte[] bytes = new byte[length];
		in.readFully(bytes);
		return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
	}

	private static Object readPayload(DataInputStream in, int type) throws IOException {
		switch (type) {
			case 1: return in.readByte();
			case 2: return in.readShort();
			case 3: return in.readInt();
			case 4: return in.readLong();
			case 5: return in.readFloat();
			case 6: return in.readDouble();
			case 7: {
				final byte[] bytes = new byte[in.readInt()];
				in.readFully(bytes);
				return bytes;
			}
			case 8: return readString(in);
			case 9: {
				final int listType = in.readUnsignedByte();
				final int size = in.readInt();
				final List<Object> values = new ArrayList<>(size);
				for (int i = 0; i < size; i++) {
					values.add(readPayload(in, listType));
				}
				return values;
			}
			case 10: {
				final Map<String, Object> map = new LinkedHashMap<>();
				while (true) {
					final int childType = in.readUnsignedByte();
					if (childType == 0) {
						return map;
					}
					final String name = readString(in);
					map.put(name, readPayload(in, childType));
				}
			}
			case 11: {
				final int[] values = new int[in.readInt()];
				for (int i = 0; i < values.length; i++) {
					values[i] = in.readInt();
				}
				return values;
			}
			case 12: {
				final long[] values = new long[in.readInt()];
				for (int i = 0; i < values.length; i++) {
					values[i] = in.readLong();
				}
				return values;
			}
			default: throw new IOException("unknown tag type " + type);
		}
	}
}
