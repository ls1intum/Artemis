package de.tum.cit.aet.artemis.shared.architecture.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CompoundElement;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.classfile.instruction.StackInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DirectMethodHandleDesc.Kind;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodType;
import java.lang.reflect.AccessFlag;
import java.lang.reflect.Method;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Stream;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.ResponseStatus;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;

/**
 * Reads from the bytecode which status codes a REST handler answers with.
 * <p>
 * ArchUnit lists the calls and field reads of a method, but not which constant feeds which call, so it cannot tell {@code status(HttpStatus.CREATED)} from a comparison with
 * {@code HttpStatus.CREATED}. This class reads the instructions instead. It collects the status of every {@link ResponseEntity} that is built in the handler, in its lambdas and
 * method references, and in the Artemis methods it gets a {@link ResponseEntity} from. The factory methods of {@link ResponseEntity} are read the same way, down to
 * {@code ResponseEntity.status} and the constructors. What it cannot read is reported in {@link Result#unreadable()}, never guessed. Every branch counts, also one that cannot be
 * reached.
 */
public final class ReturnedStatusCodes {

    private static final ClassDesc RESPONSE_ENTITY = describe(ResponseEntity.class);

    private static final Set<ClassDesc> RESPONSE_BUILDERS = Set.of(describe(ResponseEntity.BodyBuilder.class), describe(ResponseEntity.HeadersBuilder.class));

    private static final ClassDesc HTTP_STATUS = describe(HttpStatus.class);

    private static final ClassDesc HTTP_STATUS_CODE = describe(HttpStatusCode.class);

    /** The class file with the factory methods, such as {@code ok} and {@code noContent}. */
    private static final URI SPRING_FACTORIES = URI.create(ResponseEntity.class.getResource("ResponseEntity.class").toString());

    private final JavaClasses classes;

    private final Class<?> controller;

    private final SortedSet<Integer> codes = new TreeSet<>();

    private final SortedSet<String> unreadable = new TreeSet<>();

    private boolean readsOtherStatus;

    private final Set<String> visitedMethods = new HashSet<>();

    /** The functional interfaces of the lambdas and method references that were read. */
    private final Set<ClassDesc> readFunctions = new HashSet<>();

    /**
     * The codes of a handler. They are complete only if nothing was unreadable.
     *
     * @param successCodes the 2xx codes that were found
     * @param unreadable   why other codes are possible, empty if the handler could be read completely
     */
    public record Result(SortedSet<Integer> successCodes, SortedSet<String> unreadable) {
    }

    private ReturnedStatusCodes(JavaClasses classes, Class<?> controller) {
        this.classes = classes;
        this.controller = controller;
    }

    /**
     * Reads the success codes of a handler.
     *
     * @param classes    the production classes, in which the methods called by the handler are looked up
     * @param controller the concrete controller, which decides what an inherited handler calls
     * @param handler    the handler method
     * @return the success codes and what could not be read
     */
    public static Result of(JavaClasses classes, Class<?> controller, Method handler) {
        var reader = new ReturnedStatusCodes(classes, controller);
        if (handler.getGenericReturnType().getTypeName().contains(ResponseEntity.class.getName())) {
            var type = MethodType.methodType(handler.getReturnType(), handler.getParameterTypes()).describeConstable().orElseThrow();
            reader.follow(describe(controller), handler.getName(), type, false);
            if (reader.codes.isEmpty() && reader.unreadable.isEmpty()) {
                reader.unreadable.add("no ResponseEntity is built");
            }
        }
        else if (List.of(handler.getParameterTypes()).contains(HttpServletResponse.class)) {
            reader.unreadable.add("the status can be set on the HttpServletResponse");
        }
        else {
            reader.codes.add(declaredStatus(controller, handler).orElse(HttpStatus.OK.value()));
        }
        reader.codes.removeIf(code -> !HttpStatusCode.valueOf(code).is2xxSuccessful());
        if (reader.readsOtherStatus && reader.codes.size() > 1) {
            reader.unreadable.add("the status of another response is read, and the responses can differ in status");
        }
        return new Result(reader.codes, reader.unreadable);
    }

    /**
     * @param controller the controller of the handler
     * @param handler    the handler method
     * @return the code of {@link ResponseStatus} on the handler or its controller
     */
    static Optional<Integer> declaredStatus(Class<?> controller, Method handler) {
        return Stream.of(handler, controller).map(element -> AnnotatedElementUtils.findMergedAnnotation(element, ResponseStatus.class)).filter(Objects::nonNull).findFirst()
                .map(annotation -> annotation.code().value());
    }

    private static ClassDesc describe(Class<?> type) {
        return type.describeConstable().orElseThrow();
    }

    private static boolean isResponse(ClassDesc type) {
        return type.equals(RESPONSE_ENTITY) || RESPONSE_BUILDERS.contains(type);
    }

    private void read(MethodModel method) {
        List<CodeElement> code = method.code().stream().flatMap(CompoundElement::elementStream).filter(element -> element instanceof Instruction || element instanceof LabelTarget)
                .toList();
        boolean responseFromFunction = code.stream().anyMatch(ReturnedStatusCodes::passesResponseFunction);
        for (int index = 0; index < code.size(); index++) {
            CodeElement next = index + 1 < code.size() ? code.get(index + 1) : null;
            switch (code.get(index)) {
                case InvokeInstruction call -> {
                    // A dropped result is never answered.
                    if (!(next instanceof StackInstruction drop && drop.opcode() == Opcode.POP)) {
                        boolean exactOwner = call.opcode() == Opcode.INVOKESTATIC || call.opcode() == Opcode.INVOKESPECIAL;
                        readCall(call.owner().asSymbol(), call.name().stringValue(), call.typeSymbol(), exactOwner, statusAt(code, index - 1));
                    }
                }
                case InvokeDynamicInstruction lambda -> {
                    readFunctions.add(lambda.typeSymbol().returnType());
                    for (ConstantDesc argument : lambda.bootstrapArgs()) {
                        if (argument instanceof DirectMethodHandleDesc target && !target.invocationType().returnType().equals(ConstantDescs.CD_void)) {
                            boolean exactOwner = target.kind() != Kind.VIRTUAL && target.kind() != Kind.INTERFACE_VIRTUAL;
                            readCall(target.owner(), target.methodName(), MethodTypeDesc.ofDescriptor(target.lookupDescriptor()), exactOwner, Optional.empty());
                        }
                    }
                }
                case ConstantInstruction constant when constant.opcode() == Opcode.ACONST_NULL && isResponse(method.methodTypeSymbol().returnType())
                        && next instanceof ReturnInstruction ->
                    unreadable.add("null is returned instead of a response");
                case TypeCheckInstruction cast when cast.opcode() == Opcode.CHECKCAST && cast.type().asSymbol().equals(RESPONSE_ENTITY) && !responseFromFunction ->
                    unreadable.add("a response comes from a generic method such as Map.get");
                case FieldInstruction field when isResponse(field.typeSymbol()) -> unreadable.add("the field " + field.name().stringValue() + " holds a response");
                default -> {
                }
            }
        }
    }

    /** A generic method such as {@code Optional.map} can return the response of a function it gets, which is read where it is written. */
    private static boolean passesResponseFunction(CodeElement element) {
        return element instanceof InvokeDynamicInstruction lambda
                && lambda.bootstrapArgs().stream().anyMatch(argument -> argument instanceof DirectMethodHandleDesc target && isResponse(target.invocationType().returnType()));
    }

    /**
     * @param code  the instructions of a method
     * @param index the position of the last argument of a call
     * @return the status code if the argument is a constant, no code if it is the status of another response, which is read where that is built, and empty if the argument is
     *         computed, for example by a conditional expression
     */
    private static Optional<Set<Integer>> statusAt(List<CodeElement> code, int index) {
        return switch (index < 0 ? null : code.get(index)) {
            case FieldInstruction field when field.owner().asSymbol().equals(HTTP_STATUS) -> Optional.of(Set.of(HttpStatus.valueOf(field.name().stringValue()).value()));
            case ConstantInstruction constant when constant.constantValue() instanceof Integer value -> Optional.of(Set.of(value));
            case InvokeInstruction call when call.owner().asSymbol().equals(HTTP_STATUS) && call.name().equalsString("value") -> statusAt(code, index - 1);
            case InvokeInstruction call when call.owner().asSymbol().equals(RESPONSE_ENTITY) && call.typeSymbol().returnType().equals(HTTP_STATUS_CODE) -> Optional.of(Set.of());
            case null, default -> Optional.empty();
        };
    }

    private void readCall(ClassDesc owner, String name, MethodTypeDesc type, boolean exactOwner, Optional<Set<Integer>> status) {
        if (RESPONSE_BUILDERS.contains(owner)) {
            // The builder methods keep the status.
            return;
        }
        if (owner.equals(RESPONSE_ENTITY)) {
            if (name.equals("status") || name.equals(ConstantDescs.INIT_NAME)) {
                status.ifPresentOrElse(codes::addAll, () -> unreadable.add("a ResponseEntity gets a computed status"));
            }
            else if (isResponse(type.returnType())) {
                declaredMethod(SPRING_FACTORIES, name, type).ifPresentOrElse(method -> readOnce(owner, method),
                        () -> unreadable.add("ResponseEntity.%s cannot be found".formatted(name)));
            }
            else if (type.returnType().equals(HTTP_STATUS_CODE)) {
                readsOtherStatus = true;
            }
        }
        else if (name.equals(ConstantDescs.INIT_NAME) && isResponseSubclass(owner)) {
            unreadable.add("%s is built, and its status cannot be read".formatted(owner.displayName()));
        }
        else if (classes.contain(binaryName(owner))) {
            follow(owner, name, type, exactOwner);
        }
        else if (isResponse(type.returnType())) {
            unreadable.add("%s.%s builds a response outside Artemis".formatted(owner.displayName(), name));
        }
    }

    /**
     * Reads the Artemis method that a call reaches, if it returns a response. With several implementations the codes would depend on the object, so the call is unreadable.
     */
    private void follow(ClassDesc owner, String name, MethodTypeDesc type, boolean exactOwner) {
        JavaClass start = classes.get(binaryName(owner));
        List<MethodModel> implementations = new ArrayList<>();
        if (!exactOwner && start.isAssignableFrom(controller)) {
            start = classes.get(controller);
        }
        else if (!exactOwner) {
            start.getAllSubclasses().forEach(subclass -> declaredMethod(subclass, name, type).ifPresent(implementations::add));
        }
        Stream.iterate(Optional.of(start), Optional::isPresent, current -> current.get().getRawSuperclass()).flatMap(current -> declaredMethod(current.get(), name, type).stream())
                .findFirst().ifPresent(implementations::add);

        boolean returnsResponse = isResponse(type.returnType()) || name.startsWith("lambda$") || implementations.stream().anyMatch(ReturnedStatusCodes::mentionsResponse);
        implementations.removeIf(method -> method.flags().has(AccessFlag.ABSTRACT));
        if (implementations.isEmpty() && readFunctions.contains(owner)) {
            // The interface is implemented by a lambda or method reference, which was read where it was written.
            return;
        }
        if (returnsResponse && implementations.size() != 1) {
            unreadable.add("%s.%s has %d implementations".formatted(owner.displayName(), name, implementations.size()));
        }
        else if (returnsResponse) {
            readOnce(owner, implementations.getFirst());
        }
    }

    private void readOnce(ClassDesc owner, MethodModel method) {
        if (visitedMethods.add(binaryName(owner) + "#" + method.methodName().stringValue() + method.methodTypeSymbol().descriptorString())) {
            read(method);
        }
    }

    private static boolean mentionsResponse(MethodModel method) {
        return method.findAttribute(Attributes.signature())
                .map(signature -> signature.asMethodSignature().result().signatureString().contains("L" + binaryName(RESPONSE_ENTITY).replace('.', '/') + "<")).orElse(false);
    }

    /** The constructor of a subclass takes its status in its own way, as the one that {@code ResponseEntity.of(ProblemDetail)} calls. */
    private static boolean isResponseSubclass(ClassDesc type) {
        Class<?> built = ClassUtils.resolveClassName(binaryName(type), null);
        return ResponseEntity.class.isAssignableFrom(built) || ResponseEntity.HeadersBuilder.class.isAssignableFrom(built);
    }

    private static Optional<MethodModel> declaredMethod(JavaClass owner, String name, MethodTypeDesc type) {
        return owner.getSource().flatMap(source -> declaredMethod(source.getUri(), name, type));
    }

    private static Optional<MethodModel> declaredMethod(URI source, String name, MethodTypeDesc type) {
        try (InputStream classFile = source.toURL().openStream()) {
            return ClassFile.of().parse(classFile.readAllBytes()).methods().stream()
                    .filter(method -> method.methodName().equalsString(name) && method.methodTypeSymbol().equals(type)).findFirst();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String binaryName(ClassDesc type) {
        return type.packageName().isEmpty() ? type.displayName() : type.packageName() + "." + type.displayName();
    }
}
