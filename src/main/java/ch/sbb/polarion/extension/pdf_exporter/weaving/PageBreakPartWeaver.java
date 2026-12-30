package ch.sbb.polarion.extension.pdf_exporter.weaving;

import ch.sbb.polarion.extension.pdf_exporter.util.exporter.PageBreakPaperSize;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Makes Polarion's {@code PageBreakPart} keep the paper size of a page break, the attribute {@link PageBreakPaperSize#ATTRIBUTE}.
 * <p>
 * The browser sends a changed page break to the server as it is in the editor, with every attribute. {@code PageBreakPart} loses it there:
 * <ul>
 * <li>{@code render()} writes a new element with the attributes it knows. The woven code adds the paper size after the orientation.
 * Polarion skips an attribute without a value, so a page break without a paper size renders as before.</li>
 * <li>{@code merge()} takes over a change made in the editor. It writes the orientation to the original part instead of the current one,
 * so the change is lost when somebody else saved the document in between. The woven code copies both attributes to the current part.</li>
 * </ul>
 * The woven code uses types of Polarion's own bundle only and adds no branch, so it needs no wire to this bundle, and the stack map frames stay valid.
 */
public final class PageBreakPartWeaver {

    public static final String TARGET_CLASS = "com.polarion.alm.shared.rt.parts.impl.readonly.PageBreakPart";
    /** A field only the woven class has. It tells whether the class Polarion runs with is woven, by whichever start of this bundle. */
    static final String MARKER_FIELD = "pdfExporterPaperSize";

    private static final String ORIENTATION = "data-is-landscape";
    private static final String TARGET = TARGET_CLASS.replace('.', '/');
    private static final String PART = "com/polarion/alm/shared/rt/parts/CommonRichTextPart";
    private static final String ELEMENT = "com/polarion/alm/shared/html/HtmlElement";
    private static final String ELEMENT_DESCRIPTOR = "L" + ELEMENT + ";";
    private static final String ATTRIBUTES = "com/polarion/alm/shared/html/HtmlAttributesReader";
    private static final String ATTRIBUTES_BUILDER = "com/polarion/alm/shared/api/utils/html/HtmlAttributesBuilder";
    private static final String BY_NAME = "byName";
    private static final String STRING = "Ljava/lang/String;";

    private static final String RENDER_DESCRIPTOR = "(Lcom/polarion/alm/shared/api/utils/html/HtmlTagSelector;Lcom/polarion/alm/shared/rt/RichTextRenderingContext;I)V";
    private static final String MERGE_DESCRIPTOR = "(Lcom/polarion/alm/shared/rt/RichTextMergeContext;L" + PART + ";L" + PART + ";)V";
    private static final int CLIENT_PART_VARIABLE = 3;

    /**
     * @return the woven class, or {@code null} when the class does not have both places to weave exactly once
     */
    public byte @Nullable [] weave(byte @NotNull [] classBytes) {
        ClassReader reader = new ClassReader(classBytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        PartVisitor visitor = new PartVisitor(writer);
        reader.accept(visitor, 0);
        return visitor.renderPoints == 1 && visitor.mergePoints == 1 ? writer.toByteArray() : null;
    }

    private static final class PartVisitor extends ClassVisitor {
        private int renderPoints;
        private int mergePoints;

        private PartVisitor(@NotNull ClassVisitor next) {
            super(Opcodes.ASM9, next);
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
            if ("render".equals(name) && RENDER_DESCRIPTOR.equals(descriptor)) {
                return new RenderVisitor(next);
            }
            if ("merge".equals(name) && MERGE_DESCRIPTOR.equals(descriptor)) {
                return new MergeVisitor(next);
            }
            return next;
        }

        @Override
        public void visitEnd() {
            super.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC, MARKER_FIELD, "Z", null, 1).visitEnd();
            super.visitEnd();
        }

        /** {@code attributes.byName("data-is-landscape", ...)} becomes the same with {@code .byName(ATTRIBUTE, this.element.getAttribute().byName(ATTRIBUTE))} after it. */
        private final class RenderVisitor extends MethodVisitor {
            private boolean orientationLoaded;

            private RenderVisitor(@NotNull MethodVisitor next) {
                super(Opcodes.ASM9, next);
            }

            @Override
            public void visitLdcInsn(Object value) {
                super.visitLdcInsn(value);
                orientationLoaded |= ORIENTATION.equals(value);
            }

            @Override
            public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                if (orientationLoaded && ATTRIBUTES_BUILDER.equals(owner) && BY_NAME.equals(name)) {
                    orientationLoaded = false;
                    renderPoints++;
                    super.visitLdcInsn(PageBreakPaperSize.ATTRIBUTE);
                    loadOwnElement(mv);
                    readAttribute(mv, PageBreakPaperSize.ATTRIBUTE);
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                }
            }
        }

        /** Before the return: {@code this.element.setAttribute(NAME, clientPart.getElement().getAttribute().byName(NAME))} for both attributes. */
        private final class MergeVisitor extends MethodVisitor {
            private MergeVisitor(@NotNull MethodVisitor next) {
                super(Opcodes.ASM9, next);
            }

            @Override
            public void visitInsn(int opcode) {
                if (opcode == Opcodes.RETURN) {
                    mergePoints++;
                    copyFromClientPart(ORIENTATION);
                    copyFromClientPart(PageBreakPaperSize.ATTRIBUTE);
                }
                super.visitInsn(opcode);
            }

            private void copyFromClientPart(@NotNull String attribute) {
                loadOwnElement(mv);
                super.visitLdcInsn(attribute);
                super.visitVarInsn(Opcodes.ALOAD, CLIENT_PART_VARIABLE);
                super.visitMethodInsn(Opcodes.INVOKEINTERFACE, PART, "getElement", "()" + ELEMENT_DESCRIPTOR, true);
                readAttribute(mv, attribute);
                super.visitMethodInsn(Opcodes.INVOKEINTERFACE, ELEMENT, "setAttribute", "(" + STRING + STRING + ")V", true);
            }
        }

        private static void loadOwnElement(@NotNull MethodVisitor method) {
            method.visitVarInsn(Opcodes.ALOAD, 0);
            method.visitFieldInsn(Opcodes.GETFIELD, TARGET, "element", ELEMENT_DESCRIPTOR);
        }

        private static void readAttribute(@NotNull MethodVisitor method, @NotNull String attribute) {
            method.visitMethodInsn(Opcodes.INVOKEINTERFACE, ELEMENT, "getAttribute", "()L" + ATTRIBUTES + ";", true);
            method.visitLdcInsn(attribute);
            method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ATTRIBUTES, BY_NAME, "(" + STRING + ")" + STRING, false);
        }
    }
}
