package io.github.tro123n.blitzer;

/**
 * Which of the patch's hooks into Maps' own code found their place in this Maps version. Each is optional: what is
 * missing only turns its feature off (shown in the settings under Diagnose). Both stubs are rewritten by the patch.
 */
final class Hooks {
    private Hooks() {}

    /** "pins+ zoom+ route- ..." -- each hook's name, + when it is in, - when not. */
    static String applied() {
        return "";
    }

    /** The Maps version and the date it was patched. */
    static String patched() {
        return "";
    }

    /** Whether the hook named [name] is in. */
    static boolean has(String name) {
        for (String part : applied().split(" ")) if (part.equals(name + "+")) return true;
        return false;
    }

    /** Why the hook named [name] is not in, if the patch wrote it down. */
    static String problem(String name) {
        for (String line : problems().split("\n")) if (line.startsWith(name + ": ")) return line.substring(name.length() + 2);
        return "";
    }

    /** Rewritten by the patch: "name: why" for each hook that is not in, one a line. */
    static String problems() {
        return "";
    }
}
