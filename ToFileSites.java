import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TaskEvent;
import com.sun.source.util.TaskListener;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.util.List;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;

/**
 * Measures how much of a program the PathToFile Checker has anything to say about. It does not use
 * the Checker Framework. For each compiled class it prints one line, prefixed by {@code TOFILESITE},
 * for every:
 *
 * <ul>
 *   <li>{@code CALL}: call of {@code java.nio.file.Path.toFile()} or an override of it, or method
 *       reference to it (such as {@code Path::toFile})
 *   <li>{@code IMPL}: declaration of a class that implements {@code java.nio.file.Path}, with whether
 *       it inherits {@code toFile()}, overrides it with {@code throw new ...}, or overrides it
 *       otherwise
 *   <li>{@code FSIMPL}: declaration of a subclass of {@code java.nio.file.FileSystem}
 *   <li>{@code DECL}: field, parameter, local variable, or method return type whose type is {@code
 *       java.nio.file.Path} or a subtype, that is, a place where a qualifier could be written
 * </ul>
 *
 * Run it as an annotation processor: {@code javac -processor ToFileSites ...}.
 */
@SupportedAnnotationTypes("*")
public class ToFileSites extends AbstractProcessor implements TaskListener {

  private Trees trees;
  private Types types;
  private TypeMirror pathType;
  private TypeMirror fileSystemType;

  @Override
  public SourceVersion getSupportedSourceVersion() {
    return SourceVersion.latestSupported();
  }

  @Override
  public synchronized void init(ProcessingEnvironment env) {
    super.init(env);
    trees = Trees.instance(env);
    types = env.getTypeUtils();
    pathType = env.getElementUtils().getTypeElement("java.nio.file.Path").asType();
    fileSystemType = env.getElementUtils().getTypeElement("java.nio.file.FileSystem").asType();
    JavacTask.instance(env).addTaskListener(this);
  }

  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
    return false;
  }

  @Override
  public void finished(TaskEvent event) {
    // One ANALYZE event is delivered per top-level class, after it has been attributed.
    if (event.getKind() != TaskEvent.Kind.ANALYZE || event.getTypeElement() == null) {
      return;
    }
    TreePath classPath = trees.getPath(event.getTypeElement());
    if (classPath != null) {
      new SiteScanner(classPath.getCompilationUnit()).scan(classPath, null);
    }
  }

  private boolean isSubtype(TypeMirror type, TypeMirror supertype) {
    return type != null
        && type.getKind() == TypeKind.DECLARED
        && types.isSubtype(types.erasure(type), supertype);
  }

  private class SiteScanner extends TreePathScanner<Void, Void> {

    private final CompilationUnitTree unit;

    SiteScanner(CompilationUnitTree unit) {
      this.unit = unit;
    }

    private void report(String kind, Tree tree, String detail) {
      long position = trees.getSourcePositions().getStartPosition(unit, tree);
      long line = unit.getLineMap().getLineNumber(position);
      String file = unit.getSourceFile().toUri().getPath();
      System.out.println(String.join("\t", "TOFILESITE", kind, file + ":" + line, detail));
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
      Element element = trees.getElement(getCurrentPath());
      if (element instanceof ExecutableElement) {
        ExecutableElement method = (ExecutableElement) element;
        String name = method.getSimpleName().toString();
        TypeMirror declaringType = method.getEnclosingElement().asType();
        ExpressionTree select = tree.getMethodSelect();
        String receiver =
            select instanceof MemberSelectTree
                ? ((MemberSelectTree) select).getExpression().toString()
                : "this";
        if (name.equals("toFile")
            && method.getParameters().isEmpty()
            && isSubtype(declaringType, pathType)) {
          report("CALL", tree, receiver);
        }
      }
      return super.visitMethodInvocation(tree, p);
    }

    @Override
    public Void visitMemberReference(MemberReferenceTree tree, Void p) {
      Element element = trees.getElement(getCurrentPath());
      if (element instanceof ExecutableElement) {
        ExecutableElement method = (ExecutableElement) element;
        if (method.getSimpleName().contentEquals("toFile")
            && method.getParameters().isEmpty()
            && isSubtype(method.getEnclosingElement().asType(), pathType)) {
          report("CALL", tree, tree.toString());
        }
      }
      return super.visitMemberReference(tree, p);
    }

    @Override
    public Void visitClass(ClassTree tree, Void p) {
      Element element = trees.getElement(getCurrentPath());
      if (element instanceof TypeElement) {
        TypeElement type = (TypeElement) element;
        String name = type.getQualifiedName().toString();
        if (name.isEmpty()) {
          name = "(anonymous)";
        }
        boolean isInterface = type.getKind() == ElementKind.INTERFACE;
        if (!isInterface
            && isSubtype(type.asType(), pathType)
            && !types.isSameType(types.erasure(type.asType()), pathType)) {
          String toFile = "inherits toFile";
          for (Tree member : tree.getMembers()) {
            if (member instanceof MethodTree) {
              MethodTree method = (MethodTree) member;
              if (method.getName().contentEquals("toFile") && method.getParameters().isEmpty()) {
                toFile = bodyIsThrow(method) ? "toFile throws" : "overrides toFile";
              }
            }
          }
          report("IMPL", tree, name + "\t" + toFile);
        } else if (!isInterface
            && isSubtype(type.asType(), fileSystemType)
            && !types.isSameType(types.erasure(type.asType()), fileSystemType)) {
          report("FSIMPL", tree, name);
        }
      }
      return super.visitClass(tree, p);
    }

    private boolean bodyIsThrow(MethodTree method) {
      if (method.getBody() == null) {
        return false;
      }
      List<? extends StatementTree> statements = method.getBody().getStatements();
      return statements.size() == 1 && statements.get(0) instanceof ThrowTree;
    }

    @Override
    public Void visitVariable(VariableTree tree, Void p) {
      Element element = trees.getElement(getCurrentPath());
      if (element != null && isSubtype(element.asType(), pathType)) {
        ElementKind kind = element.getKind();
        String what =
            kind == ElementKind.FIELD
                ? "field"
                : kind == ElementKind.PARAMETER ? "parameter" : "local";
        report("DECL", tree, what + "\t" + element.getSimpleName());
      }
      return super.visitVariable(tree, p);
    }

    @Override
    public Void visitMethod(MethodTree tree, Void p) {
      Element element = trees.getElement(getCurrentPath());
      if (element instanceof ExecutableElement
          && element.getKind() == ElementKind.METHOD
          && isSubtype(((ExecutableElement) element).getReturnType(), pathType)) {
        report("DECL", tree, "return\t" + element.getSimpleName());
      }
      return super.visitMethod(tree, p);
    }
  }
}
