package de.tum.cit.aet.artemis.shared.architecture;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;

import org.apache.commons.lang3.ClassUtils;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;

/**
 * Finds the types of the values that the production code passes to methods which declare no more than {@code Object}.
 * <p>
 * ArchUnit knows which method is called, but not with what, so it alone cannot check the content of a websocket message or of a JSON document. The class file has the answer:
 * this class follows an argument back to the instruction that produced it and reads the type of that variable, field, method result or constructor, including its type
 * arguments. A method that merely passes on its own {@code Object} parameter is treated like the method it calls, so its callers are inspected instead.
 */
final class PassedTypes {

    /**
     * The argument of one call.
     *
     * @param caller  the class that contains the call
     * @param line    the line of the call
     * @param method  the called method
     * @param classes the classes that the type of the argument consists of
     * @param known   whether this is the complete type, rather than one with an open type variable
     */
    record Argument(Class<?> caller, int line, String method, Set<Class<?>> classes, boolean known) {
    }

    /** A method whose argument is inspected, as the class file names it. */
    private record Target(String owner, String name, String descriptor, int argument) {
    }

    private record Work(JavaClass caller, Target target) {
    }

    private record Code(JavaClass owner, MethodNode method, Frame<SourceValue>[] frames) {

        Frame<SourceValue> frameAt(AbstractInsnNode instruction) {
            return frames[method.instructions.indexOf(instruction)];
        }
    }

    /** What is known about a value: the classes of its type and whether something is still open. */
    private static final class Found {

        private final Set<Class<?>> classes = new LinkedHashSet<>();

        private final Set<TypeVariable<?>> variables = new HashSet<>();

        private boolean known = true;
    }

    private final JavaClasses classes;

    private final Map<JavaClass, List<Code>> codeByClass = new HashMap<>();

    private final Deque<Work> work = new ArrayDeque<>();

    private final Set<Work> seen = new HashSet<>();

    private final List<Argument> arguments = new ArrayList<>();

    private PassedTypes(JavaClasses classes) {
        this.classes = classes;
    }

    /**
     * Inspects one argument of every call that a rule is interested in.
     *
     * @param classes           the classes whose calls are inspected
     * @param inspectedArgument the position of the argument to inspect for a call, or a negative number to leave the call out
     * @return the arguments that were found
     */
    static List<Argument> of(JavaClasses classes, ToIntFunction<JavaCodeUnitAccess<?>> inspectedArgument) {
        PassedTypes passedTypes = new PassedTypes(classes);
        for (JavaClass javaClass : classes) {
            for (JavaAccess<?> access : javaClass.getAccessesFromSelf()) {
                if (access instanceof JavaCodeUnitAccess<?> use && inspectedArgument.applyAsInt(use) >= 0) {
                    if (use instanceof JavaCall<?> call) {
                        passedTypes.inspect(call, inspectedArgument.applyAsInt(call));
                    }
                    else {
                        // a method reference, whose argument appears nowhere
                        passedTypes.arguments.add(new Argument(javaClass.reflect(), use.getLineNumber(), use.getName(), Set.of(), false));
                    }
                }
            }
        }
        while (!passedTypes.work.isEmpty()) {
            passedTypes.process(passedTypes.work.remove());
        }
        return passedTypes.arguments;
    }

    /**
     * Lists the classes that a type consists of, including its type arguments.
     *
     * @param type the type
     * @return its classes
     */
    static Set<Class<?>> classesIn(java.lang.reflect.Type type) {
        Found found = new Found();
        collect(type, found);
        return found.classes;
    }

    private void inspect(JavaCall<?> call, int argument) {
        Work next = new Work(call.getOriginOwner(), new Target(Type.getInternalName(call.getTargetOwner().reflect()), call.getTarget().getName(), descriptorOf(call), argument));
        if (seen.add(next)) {
            work.add(next);
        }
    }

    private static String descriptorOf(JavaCall<?> call) {
        return Type.getMethodDescriptor(Type.getType(call.getTarget().getRawReturnType().reflect()),
                call.getTarget().getRawParameterTypes().stream().map(JavaClass::reflect).map(Type::getType).toArray(Type[]::new));
    }

    private void process(Work next) {
        Target target = next.target();
        for (Code code : codeOf(next.caller())) {
            for (AbstractInsnNode instruction : code.method().instructions) {
                if (instruction instanceof MethodInsnNode call && call.name.equals(target.name()) && call.desc.equals(target.descriptor()) && call.owner.equals(target.owner())
                        && code.frameAt(call) != null) {
                    Found found = new Found();
                    trace(code, argumentOf(code, call, target.argument()), found, new HashSet<>());
                    arguments.add(new Argument(next.caller().reflect(), lineOf(call), target.name(), found.classes, found.known));
                }
            }
        }
    }

    /** Collects the type of a value from each instruction that may have produced it. */
    private void trace(Code code, SourceValue value, Found found, Set<AbstractInsnNode> visited) {
        for (AbstractInsnNode producer : value.insns) {
            if (!visited.add(producer)) {
                continue;
            }
            switch (producer) {
                case VarInsnNode load when load.getOpcode() == Opcodes.ALOAD -> traceVariable(code, load, found, visited);
                case MethodInsnNode call -> traceResult(code, call, found, visited);
                case FieldInsnNode field -> collectDeclared(fieldType(field), found);
                case InvokeDynamicInsnNode lambda -> collectErased(resultOfLambda(lambda), found);
                case TypeInsnNode type when type.getOpcode() != Opcodes.INSTANCEOF -> collectErased(Type.getObjectType(type.desc), found);
                case LdcInsnNode constant when constant.cst instanceof Type type -> found.classes.add(classOf(type));
                case AbstractInsnNode copy when copy.getOpcode() >= Opcodes.DUP && copy.getOpcode() <= Opcodes.DUP2_X2 -> trace(code, topOfStack(code, copy), found, visited);
                case AbstractInsnNode constant when constant.getOpcode() >= Opcodes.ACONST_NULL && constant.getOpcode() <= Opcodes.LDC -> {
                    // null, a number or a text
                }
                default -> found.known = false;
            }
        }
    }

    private void traceVariable(Code code, VarInsnNode load, Found found, Set<AbstractInsnNode> visited) {
        Optional<String> declared = declaredType(code, load);
        if (declared.isPresent() && collectSignature(declared.get(), found)) {
            return;
        }
        Set<AbstractInsnNode> stores = code.frameAt(load).getLocal(load.var).insns;
        if (stores.isEmpty()) {
            passOn(code, load.var, found);
        }
        for (AbstractInsnNode store : stores) {
            trace(code, topOfStack(code, store), found, visited);
        }
    }

    private static SourceValue topOfStack(Code code, AbstractInsnNode instruction) {
        Frame<SourceValue> frame = code.frameAt(instruction);
        return frame.getStack(frame.getStackSize() - 1);
    }

    /** The method only passes on its own parameter, so whoever calls it decides about the type. */
    private void passOn(Code code, int variable, Found found) {
        MethodNode method = code.method();
        int slot = (method.access & Opcodes.ACC_STATIC) == 0 ? 1 : 0;
        Type[] parameters = Type.getArgumentTypes(method.desc);
        for (int parameter = 0; parameter < parameters.length; parameter++) {
            if (slot == variable) {
                int argument = parameter;
                List<? extends JavaAccess<?>> uses = usesOf(code.owner(), method);
                uses.stream().filter(JavaCall.class::isInstance).forEach(call -> inspect((JavaCall<?>) call, argument));
                // nobody calls it directly, or a method reference hides what is passed
                found.known &= !uses.isEmpty() && uses.stream().allMatch(JavaCall.class::isInstance);
                return;
            }
            slot += parameters[parameter].getSize();
        }
        found.known = false;
    }

    /** Finds the callers of a method, including those that only know the interface or superclass that declares it. */
    private List<? extends JavaAccess<?>> usesOf(JavaClass owner, MethodNode method) {
        return Stream.of(Set.of(owner), owner.getAllRawSuperclasses(), owner.getAllRawInterfaces()).flatMap(Collection::stream).flatMap(type -> type.getCodeUnits().stream())
                .filter(unit -> unit.getName().equals(method.name) && unit.getDescriptor().equals(method.desc)).flatMap(unit -> unit.getAccessesToSelf().stream())
                .filter(use -> classes.contain(use.getOriginOwner().getName())).toList();
    }

    private void traceResult(Code code, MethodInsnNode call, Found found, Set<AbstractInsnNode> visited) {
        Method method = methodOf(call);
        Found result = new Found();
        collectDeclared(method.getGenericReturnType(), result);
        found.classes.addAll(result.classes);
        found.known &= result.known;
        for (TypeVariable<?> variable : result.variables) {
            boolean traced = false;
            if (variable.getGenericDeclaration() instanceof Class<?>) {
                Frame<SourceValue> frame = code.frameAt(call);
                trace(code, frame.getStack(frame.getStackSize() - method.getParameterCount() - 1), found, visited);
                traced = true;
            }
            else {
                for (int argument = 0; argument < method.getParameterCount(); argument++) {
                    Found parameter = new Found();
                    collect(method.getGenericParameterTypes()[argument], parameter);
                    if (parameter.variables.contains(variable)) {
                        trace(code, argumentOf(code, call, argument), found, visited);
                        traced = true;
                    }
                }
            }
            found.known &= traced;
        }
    }

    private static SourceValue argumentOf(Code code, MethodInsnNode call, int argument) {
        Frame<SourceValue> frame = code.frameAt(call);
        return frame.getStack(frame.getStackSize() - Type.getArgumentTypes(call.desc).length + argument);
    }

    private static Optional<String> declaredType(Code code, VarInsnNode load) {
        var instructions = code.method().instructions;
        int position = instructions.indexOf(load);
        return Stream.ofNullable(code.method().localVariables).flatMap(List::stream)
                .filter(local -> local.index == load.var && instructions.indexOf(local.start) <= position && position < instructions.indexOf(local.end)).findFirst()
                .map(local -> local.signature != null ? local.signature : local.desc);
    }

    private static Type resultOfLambda(InvokeDynamicInsnNode lambda) {
        boolean isLambda = lambda.bsmArgs.length == 3 && lambda.bsmArgs[1] instanceof Handle;
        if (!isLambda) {
            return Type.getReturnType(lambda.desc);
        }
        return ((Type) lambda.bsmArgs[2]).getReturnType();
    }

    /** Collects a type without type arguments. For a generic class they are unknown, while an anonymous class such as a type reference names them. */
    private static void collectErased(Type type, Found found) {
        Class<?> erased = classOf(type);
        if (erased.isAnonymousClass()) {
            collect(erased.getGenericSuperclass(), found);
            return;
        }
        found.classes.add(erased);
        found.known &= erased.getTypeParameters().length == 0;
    }

    private static void collectDeclared(java.lang.reflect.Type type, Found found) {
        if (type.equals(Object.class)) {
            found.known = false;
        }
        else {
            collect(type, found);
        }
    }

    private static boolean collectSignature(String signature, Found found) {
        Set<Class<?>> named = new LinkedHashSet<>();
        boolean[] open = { false };
        new SignatureReader(signature).acceptType(new SignatureVisitor(Opcodes.ASM9) {

            private String name;

            @Override
            public void visitClassType(String internalName) {
                name = internalName;
                named.add(classOf(Type.getObjectType(name)));
            }

            @Override
            public void visitInnerClassType(String innerName) {
                name = name + "$" + innerName;
                named.add(classOf(Type.getObjectType(name)));
            }

            @Override
            public void visitTypeVariable(String variable) {
                open[0] = true;
            }

            @Override
            public void visitTypeArgument() {
                open[0] = true;
            }
        });
        boolean raw = signature.indexOf('<') < 0 && named.stream().anyMatch(type -> type.getTypeParameters().length > 0);
        if (open[0] || raw || named.equals(Set.of(Object.class))) {
            return false;
        }
        found.classes.addAll(named);
        return true;
    }

    private static void collect(java.lang.reflect.Type type, Found found) {
        switch (type) {
            case Class<?> named -> found.classes.add(named);
            case ParameterizedType parameterized -> {
                collect(parameterized.getRawType(), found);
                Arrays.stream(parameterized.getActualTypeArguments()).forEach(argument -> collect(argument, found));
            }
            case GenericArrayType array -> collect(array.getGenericComponentType(), found);
            case WildcardType wildcard -> Stream.of(wildcard.getUpperBounds(), wildcard.getLowerBounds()).flatMap(Arrays::stream).forEach(bound -> collect(bound, found));
            case TypeVariable<?> variable -> found.variables.add(variable);
            default -> found.known = false;
        }
    }

    private static java.lang.reflect.Type fieldType(FieldInsnNode field) {
        for (Class<?> owner = classOf(Type.getObjectType(field.owner)); owner != null; owner = owner.getSuperclass()) {
            for (Field candidate : owner.getDeclaredFields()) {
                if (candidate.getName().equals(field.name)) {
                    return candidate.getGenericType();
                }
            }
        }
        throw new IllegalStateException("No field " + field.owner + "." + field.name);
    }

    private static Method methodOf(MethodInsnNode call) {
        Class<?> owner = classOf(Type.getObjectType(call.owner));
        Stream<Class<?>> hierarchy = Stream.of(List.<Class<?>>of(owner), ClassUtils.getAllSuperclasses(owner), ClassUtils.getAllInterfaces(owner)).flatMap(List::stream);
        return hierarchy.flatMap(type -> Arrays.stream(type.getDeclaredMethods()))
                .filter(method -> method.getName().equals(call.name) && Type.getMethodDescriptor(method).equals(call.desc)).findFirst()
                .orElseThrow(() -> new IllegalStateException("No method " + call.owner + "." + call.name + call.desc));
    }

    private static Class<?> classOf(Type type) {
        try {
            return ClassUtils.getClass(Thread.currentThread().getContextClassLoader(), type.getClassName(), false);
        }
        catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int lineOf(AbstractInsnNode instruction) {
        AbstractInsnNode current = instruction;
        while (current != null && !(current instanceof LineNumberNode)) {
            current = current.getPrevious();
        }
        return current instanceof LineNumberNode number ? number.line : 0;
    }

    private List<Code> codeOf(JavaClass owner) {
        return codeByClass.computeIfAbsent(owner, PassedTypes::readCode);
    }

    private static List<Code> readCode(JavaClass owner) {
        ClassNode node = new ClassNode();
        try (InputStream classFile = owner.getSource().orElseThrow().getUri().toURL().openStream()) {
            new ClassReader(classFile).accept(node, ClassReader.SKIP_FRAMES);
            List<Code> code = new ArrayList<>();
            for (MethodNode method : node.methods) {
                code.add(new Code(owner, method, new Analyzer<>(new SourceInterpreter()).analyze(node.name, method)));
            }
            return code;
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        catch (AnalyzerException e) {
            throw new IllegalStateException("Cannot analyze " + owner.getName(), e);
        }
    }
}
