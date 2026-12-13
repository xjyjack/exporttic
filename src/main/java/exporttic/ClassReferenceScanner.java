package exporttic;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class ClassReferenceScanner {

    private static final int[] OPCODE_LEN = new int[256];

    static {
        OPCODE_LEN[0x10] = 1;
        OPCODE_LEN[0x11] = 2;
        OPCODE_LEN[0x12] = 1;
        OPCODE_LEN[0x13] = 2;
        OPCODE_LEN[0x14] = 2;
        for (int i = 0x15; i <= 0x19; i++) {
            OPCODE_LEN[i] = 1;
        }
        for (int i = 0x36; i <= 0x3a; i++) {
            OPCODE_LEN[i] = 1;
        }
        OPCODE_LEN[0x84] = 2;
        for (int i = 0x99; i <= 0xa8; i++) {
            OPCODE_LEN[i] = 2;
        }
        OPCODE_LEN[0xa9] = 1;
        for (int i = 0xb2; i <= 0xb8; i++) {
            OPCODE_LEN[i] = 2;
        }
        OPCODE_LEN[0xb9] = 4;
        OPCODE_LEN[0xba] = 4;
        OPCODE_LEN[0xbb] = 2;
        OPCODE_LEN[0xbc] = 1;
        OPCODE_LEN[0xbd] = 2;
        OPCODE_LEN[0xc0] = 2;
        OPCODE_LEN[0xc1] = 2;
        OPCODE_LEN[0xc5] = 3;
        OPCODE_LEN[0xc6] = 2;
        OPCODE_LEN[0xc7] = 2;
        OPCODE_LEN[0xc8] = 4;
        OPCODE_LEN[0xc9] = 4;
    }

    private ClassReferenceScanner() {
    }

    public static Set<String> scan(Class<?> type) {
        Set<String> out = new LinkedHashSet<String>();
        for (Map.Entry<String, Set<String>> entry : scanMethods(type).entrySet()) {
            out.add(entry.getKey());
            out.addAll(entry.getValue());
        }
        return out;
    }

    public static Map<String, Set<String>> scanMethods(Class<?> type) {
        Map<String, Set<String>> out = new LinkedHashMap<String, Set<String>>();
        try {
            byte[] data = readClass(type);
            if (data == null) {
                return out;
            }
            ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN);
            buf.getInt();
            buf.getShort();
            buf.getShort();
            int cpCount = buf.getShort() & 0xFFFF;
            String[] utf8 = new String[cpCount];
            int[] tags = new int[cpCount];
            int[] nameIndex = new int[cpCount];
            int[] classIndex = new int[cpCount];
            int[] natIndex = new int[cpCount];
            int[] natNameIndex = new int[cpCount];
            int[] stringIndex = new int[cpCount];
            for (int i = 1; i < cpCount; i++) {
                int tag = buf.get() & 0xFF;
                tags[i] = tag;
                if (tag == 1) {
                    int len = buf.getShort() & 0xFFFF;
                    byte[] bytes = new byte[len];
                    buf.get(bytes);
                    utf8[i] = new String(bytes, StandardCharsets.UTF_8);
                } else if (tag == 7) {
                    nameIndex[i] = buf.getShort() & 0xFFFF;
                } else if (tag == 8) {
                    stringIndex[i] = buf.getShort() & 0xFFFF;
                } else if (tag == 9 || tag == 10 || tag == 11) {
                    classIndex[i] = buf.getShort() & 0xFFFF;
                    natIndex[i] = buf.getShort() & 0xFFFF;
                } else if (tag == 12) {
                    natNameIndex[i] = buf.getShort() & 0xFFFF;
                    buf.getShort();
                } else if (tag == 3 || tag == 4) {
                    buf.position(buf.position() + 4);
                } else if (tag == 5 || tag == 6) {
                    buf.position(buf.position() + 8);
                    i++;
                } else if (tag == 15) {
                    buf.position(buf.position() + 3);
                } else if (tag == 16) {
                    buf.position(buf.position() + 2);
                } else if (tag == 17 || tag == 18) {
                    buf.position(buf.position() + 4);
                } else if (tag == 19 || tag == 20) {
                    buf.position(buf.position() + 2);
                } else {
                    return out;
                }
            }
            buf.getShort();
            buf.getShort();
            buf.getShort();
            int interfaceCount = buf.getShort() & 0xFFFF;
            buf.position(buf.position() + interfaceCount * 2);
            int fieldCount = buf.getShort() & 0xFFFF;
            for (int i = 0; i < fieldCount; i++) {
                buf.position(buf.position() + 6);
                int attrCount = buf.getShort() & 0xFFFF;
                for (int j = 0; j < attrCount; j++) {
                    buf.getShort();
                    int len = buf.getInt();
                    buf.position(buf.position() + len);
                }
            }
            int methodCount = buf.getShort() & 0xFFFF;
            for (int i = 0; i < methodCount; i++) {
                buf.getShort();
                int methodNameIndex = buf.getShort() & 0xFFFF;
                int descriptorIndex = buf.getShort() & 0xFFFF;
                int attrCount = buf.getShort() & 0xFFFF;
                String methodName = utf8Of(utf8, methodNameIndex);
                Set<String> refs = new LinkedHashSet<String>();
                String descriptor = utf8Of(utf8, descriptorIndex);
                if (descriptor != null) {
                    refs.add(descriptor);
                }
                for (int j = 0; j < attrCount; j++) {
                    int attrNameIndex = buf.getShort() & 0xFFFF;
                    int len = buf.getInt();
                    int end = buf.position() + len;
                    if ("Code".equals(utf8Of(utf8, attrNameIndex))) {
                        buf.getShort();
                        buf.getShort();
                        int codeLength = buf.getInt();
                        int codeStart = buf.position();
                        scanCode(buf, codeStart, codeLength, utf8, tags, nameIndex,
                                classIndex, natIndex, natNameIndex, stringIndex, refs);
                        buf.position(codeStart + codeLength);
                    }
                    buf.position(end);
                }
                if (methodName != null) {
                    Set<String> existing = out.get(methodName);
                    if (existing == null) {
                        out.put(methodName, refs);
                    } else {
                        existing.addAll(refs);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void scanCode(ByteBuffer buf, int start, int length, String[] utf8, int[] tags,
                                 int[] nameIndex, int[] classIndex, int[] natIndex,
                                 int[] natNameIndex, int[] stringIndex, Set<String> refs) {
        int pc = start;
        int end = start + length;
        while (pc < end) {
            int op = buf.get(pc) & 0xFF;
            if (op == 0xaa) {
                int p = pc + 1;
                p += (4 - ((p - start) % 4)) % 4;
                if (p + 12 > end) {
                    return;
                }
                int low = buf.getInt(p + 4);
                int high = buf.getInt(p + 8);
                pc = p + 12 + (high - low + 1) * 4;
                continue;
            }
            if (op == 0xab) {
                int p = pc + 1;
                p += (4 - ((p - start) % 4)) % 4;
                if (p + 8 > end) {
                    return;
                }
                int pairs = buf.getInt(p + 4);
                pc = p + 8 + pairs * 8;
                continue;
            }
            if (op == 0xc4) {
                if (pc + 1 >= end) {
                    return;
                }
                int next = buf.get(pc + 1) & 0xFF;
                pc += (next == 0x84) ? 6 : 4;
                continue;
            }
            if (op == 0x12) {
                addConstant(buf.get(pc + 1) & 0xFF, utf8, tags, nameIndex, classIndex, natIndex, natNameIndex, stringIndex, refs);
            } else if (op == 0x13 || op == 0x14) {
                addConstant(buf.getShort(pc + 1) & 0xFFFF, utf8, tags, nameIndex, classIndex, natIndex, natNameIndex, stringIndex, refs);
            } else if (op >= 0xb2 && op <= 0xb8) {
                addConstant(buf.getShort(pc + 1) & 0xFFFF, utf8, tags, nameIndex, classIndex, natIndex, natNameIndex, stringIndex, refs);
            } else if (op == 0xb9) {
                addConstant(buf.getShort(pc + 1) & 0xFFFF, utf8, tags, nameIndex, classIndex, natIndex, natNameIndex, stringIndex, refs);
            } else if (op == 0xbb || op == 0xbd || op == 0xc0 || op == 0xc1 || op == 0xc5) {
                addConstant(buf.getShort(pc + 1) & 0xFFFF, utf8, tags, nameIndex, classIndex, natIndex, natNameIndex, stringIndex, refs);
            }
            pc += 1 + OPCODE_LEN[op];
        }
    }

    private static void addConstant(int index, String[] utf8, int[] tags, int[] nameIndex,
                                    int[] classIndex, int[] natIndex, int[] natNameIndex,
                                    int[] stringIndex, Set<String> refs) {
        if (index <= 0 || index >= utf8.length) {
            return;
        }
        int tag = tags[index];
        if (tag == 8) {
            addSimpleName(utf8Of(utf8, stringIndex[index]), refs);
        } else if (tag == 7) {
            addSimpleName(utf8Of(utf8, nameIndex[index]), refs);
        } else if (tag == 9 || tag == 10 || tag == 11) {
            addSimpleName(utf8Of(utf8, nameIndex[classIndex[index]]), refs);
            int nat = natIndex[index];
            if (nat > 0 && nat < utf8.length) {
                addSimpleName(utf8Of(utf8, natNameIndex[nat]), refs);
            }
        }
    }

    private static void addSimpleName(String value, Set<String> refs) {
        if (value == null || value.isEmpty()) {
            return;
        }
        String name = value;
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        refs.add(name);
    }

    private static String utf8Of(String[] utf8, int index) {
        if (index <= 0 || index >= utf8.length) {
            return null;
        }
        return utf8[index];
    }

    private static byte[] readClass(Class<?> type) {
        try {
            String path = type.getName().replace('.', '/') + ".class";
            InputStream in = type.getClassLoader() == null
                    ? ClassLoader.getSystemResourceAsStream(path)
                    : type.getClassLoader().getResourceAsStream(path);
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = in.read(chunk)) >= 0) {
                buffer.write(chunk, 0, read);
            }
            in.close();
            return buffer.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }
}
