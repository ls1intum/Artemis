package de.tum.cit.aet.artemis.shared.architecture;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.LineNumber;
import java.lang.constant.ClassDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.repository.Repository;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethodReference;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepositoryCustom;

/**
 * Finds the repositories and the repository that an access uses.
 */
final class Repositories {

    private Repositories() {
    }

    /**
     * An interface whose abstract methods Spring Data implements. It either extends {@link Repository}, or a repository extends it and none of our classes implements it.
     *
     * @param javaClass the class to check
     * @return whether the class is such an interface
     */
    static boolean isRepository(JavaClass javaClass) {
        return javaClass.isInterface() && (javaClass.isAssignableTo(Repository.class) || isExtendedByRepository(javaClass)
                && !javaClass.isEquivalentTo(ArtemisJpaRepositoryCustom.class) && javaClass.getAllSubclasses().stream().allMatch(JavaClass::isInterface));
    }

    private static boolean isExtendedByRepository(JavaClass javaClass) {
        return javaClass.getAllSubclasses().stream().anyMatch(subclass -> subclass.isInterface() && subclass.isAssignableTo(Repository.class));
    }

    /**
     * For a call, this is the owner of the target. A reference to an inherited method, for example {@code courseRepository::findById}, names only the interface that declares the
     * method. The repository is then read from the class file.
     *
     * @param access a call or a method reference
     * @return the owner of the target, or the repositories that the references to this method in the same line use
     */
    static Set<JavaClass> ownersOf(JavaAccess<?> access) {
        JavaClass declaringClass = access.getTargetOwner();
        if (!(access instanceof JavaMethodReference) || !declaringClass.isInterface() || !isExtendedByRepository(declaringClass)) {
            return Set.of(declaringClass);
        }
        Set<String> names = receiversOf(access);
        Set<JavaClass> repositories = declaringClass.getAllSubclasses().stream().filter(subclass -> names.contains(subclass.getName())).collect(Collectors.toSet());
        return repositories.isEmpty() ? Set.of(declaringClass) : repositories;
    }

    private static Set<String> receiversOf(JavaAccess<?> reference) {
        Set<String> receivers = new HashSet<>();
        for (MethodModel method : ClassFile.of().parse(readClassFile(reference.getOriginOwner())).methods()) {
            int line = 0;
            for (CodeElement element : method.code().map(CodeModel::elementList).orElse(List.of())) {
                if (element instanceof LineNumber lineNumber) {
                    line = lineNumber.line();
                }
                else if (line == reference.getLineNumber() && element instanceof InvokeDynamicInstruction instruction && creates(instruction, reference)) {
                    receivers.add(receiverOf(instruction));
                }
            }
        }
        return receivers;
    }

    private static boolean creates(InvokeDynamicInstruction instruction, JavaAccess<?> reference) {
        return instruction.bootstrapArgs().stream().anyMatch(argument -> argument instanceof DirectMethodHandleDesc method && method.methodName().equals(reference.getName())
                && nameOf(method.owner()).equals(reference.getTargetOwner().getName()));
    }

    /** {@code repository::findById} captures the repository, {@code CourseRepository::findById} expects it as the first argument. */
    private static String receiverOf(InvokeDynamicInstruction instruction) {
        MethodTypeDesc captured = instruction.typeSymbol();
        return nameOf(captured.parameterCount() > 0 ? captured.parameterType(0) : ((MethodTypeDesc) instruction.bootstrapArgs().get(2)).parameterType(0));
    }

    private static String nameOf(ClassDesc type) {
        return type.packageName() + "." + type.displayName();
    }

    private static byte[] readClassFile(JavaClass javaClass) {
        try (InputStream classFile = javaClass.getSource().orElseThrow().getUri().toURL().openStream()) {
            return classFile.readAllBytes();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
