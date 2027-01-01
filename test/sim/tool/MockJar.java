import java.io.*; import java.util.*; import java.util.zip.*;
import jdk.internal.org.objectweb.asm.*;

/**
 * O android.jar só traz métodos que rebentam com "Stub!". Aqui passam a não fazer nada (devolvem 0, falso ou null) e
 * tudo fica aberto a subclasses, para se poder montar um telemóvel de faz de conta à volta da app verdadeira.
 */
public class MockJar {
    static final int OPEN = ~(Opcodes.ACC_FINAL | Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED);
    public static void main(String[] a) throws Exception {
        try (ZipFile z = new ZipFile(a[0]); ZipOutputStream o = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(a[1])))) {
            for (ZipEntry e : Collections.list(z.entries())) {
                String n = e.getName();
                if (!n.endsWith(".class") || !(n.startsWith("android/") || n.startsWith("com/android") || n.startsWith("dalvik/"))) continue;
                ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
                new ClassReader(z.getInputStream(e).readAllBytes()).accept(new ClassVisitor(Opcodes.ASM8, w) {
                    boolean face;
                    @Override public void visit(int v, int acc, String name, String sig, String sup, String[] in) { me = name; face = (acc & Opcodes.ACC_INTERFACE) != 0; super.visit(face ? Opcodes.V1_8 : Opcodes.V1_5, (acc & Opcodes.ACC_ENUM) != 0 ? acc : acc & ~Opcodes.ACC_FINAL, name, sig, sup, in); }
                    @Override public FieldVisitor visitField(int acc, String name, String d, String sig, Object v) { return super.visitField(face || v != null ? acc : acc & ~Opcodes.ACC_FINAL, name, d, sig, v); }
                    String me;
                    /** O que é mais recente do que este android.jar e a app procura por reflexão. */
                    @Override public void visitEnd() {
                        String b = "android/hardware/camera2/";
                        if (me.equals(b + "CaptureRequest")) for (String k : new String[]{"CONTROL_ZOOM_RATIO", "CONTROL_ENABLE_ZSL"}) super.visitField(9, k, "L" + b + "CaptureRequest$Key;", null, null);
                        if (me.equals(b + "CameraCharacteristics")) { for (String k : new String[]{"CONTROL_ZOOM_RATIO_RANGE", "REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES"}) super.visitField(9, k, "L" + b + "CameraCharacteristics$Key;", null, null); none("getPhysicalCameraIds", "()Ljava/util/Set;"); }
                        if (me.equals(b + "TotalCaptureResult")) none("getPhysicalCameraResults", "()Ljava/util/Map;");
                        if (me.equals(b + "CameraDevice")) none("createCaptureSessionByOutputConfigurations", "(Ljava/util/List;L" + b + "CameraCaptureSession$StateCallback;Landroid/os/Handler;)V");
                        super.visitEnd();
                    }
                    @Override public void visitInnerClass(String n, String o, String i, int acc) { super.visitInnerClass(n, o, i, acc & ~Opcodes.ACC_FINAL); }
                    void none(String n, String d) { MethodVisitor m = super.visitMethod(1, n, d, null, null); m.visitCode(); if (d.endsWith("V")) m.visitInsn(Opcodes.RETURN); else { m.visitInsn(Opcodes.ACONST_NULL); m.visitInsn(Opcodes.ARETURN); } m.visitMaxs(1, 9); m.visitEnd(); }
                    @Override public MethodVisitor visitMethod(int acc, String name, String d, String sig, String[] ex) {
                        boolean init = name.startsWith("<");
                        if (!face && (acc & Opcodes.ACC_ABSTRACT) != 0) {   // os abstratos também passam a não fazer nada
                            MethodVisitor m = super.visitMethod(acc & ~Opcodes.ACC_ABSTRACT, name, d, sig, ex); m.visitCode(); int k = Type.getReturnType(d).getSort();
                            m.visitInsn(k == Type.VOID ? Opcodes.NOP : k == Type.LONG ? Opcodes.LCONST_0 : k == Type.FLOAT ? Opcodes.FCONST_0 : k == Type.DOUBLE ? Opcodes.DCONST_0 : k >= Type.ARRAY ? Opcodes.ACONST_NULL : Opcodes.ICONST_0);
                            m.visitInsn(Type.getReturnType(d).getOpcode(Opcodes.IRETURN)); m.visitMaxs(2, 9); m.visitEnd();
                            return null;
                        }
                        MethodVisitor m = super.visitMethod(name.equals("<clinit>") ? acc : init ? acc & OPEN | Opcodes.ACC_PUBLIC : acc & ~Opcodes.ACC_FINAL, name, d, sig, ex);
                        if (name.equals("<clinit>")) return m;
                        final Type r = Type.getReturnType(d);
                        return new MethodVisitor(Opcodes.ASM8, m) {
                            boolean gone;
                            void end() {
                                gone = true;
                                switch (r.getSort()) {
                                    case Type.VOID: super.visitInsn(Opcodes.RETURN); break;
                                    case Type.LONG: super.visitInsn(Opcodes.LCONST_0); super.visitInsn(Opcodes.LRETURN); break;
                                    case Type.FLOAT: super.visitInsn(Opcodes.FCONST_0); super.visitInsn(Opcodes.FRETURN); break;
                                    case Type.DOUBLE: super.visitInsn(Opcodes.DCONST_0); super.visitInsn(Opcodes.DRETURN); break;
                                    case Type.OBJECT: case Type.ARRAY: super.visitInsn(Opcodes.ACONST_NULL); super.visitInsn(Opcodes.ARETURN); break;
                                    default: super.visitInsn(Opcodes.ICONST_0); super.visitInsn(Opcodes.IRETURN);
                                }
                            }
                            @Override public void visitTypeInsn(int op, String t) { if (!gone && op == Opcodes.NEW && t.equals("java/lang/RuntimeException")) end(); else if (!gone) super.visitTypeInsn(op, t); }
                            @Override public void visitInsn(int op) { if (!gone) super.visitInsn(op); }
                            @Override public void visitVarInsn(int op, int v) { if (!gone) super.visitVarInsn(op, v); }
                            @Override public void visitIntInsn(int op, int v) { if (!gone) super.visitIntInsn(op, v); }
                            @Override public void visitLdcInsn(Object v) { if (!gone) super.visitLdcInsn(v); }
                            @Override public void visitJumpInsn(int op, Label l) { if (!gone) super.visitJumpInsn(op, l); }
                            @Override public void visitFieldInsn(int op, String o, String n, String d) { if (!gone) super.visitFieldInsn(op, o, n, d); }
                            @Override public void visitMethodInsn(int op, String o, String n, String d, boolean i) { if (!gone) super.visitMethodInsn(op, o, n, d, i); }
                        };
                    }
                }, 0);
                o.putNextEntry(new ZipEntry(n)); o.write(w.toByteArray());
            }
        }
    }
}
