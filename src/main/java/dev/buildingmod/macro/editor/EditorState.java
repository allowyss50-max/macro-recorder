package dev.buildingmod.macro.editor;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps one editing session alive between openings of the editor (so undo survives closing it),
 * and pushes every change to {@link Services#selected} and the library.
 */
final class EditorState {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    static EditorSession session;
    static EditorCommands commands;
    /** The program we last handed to Services.selected (to notice outside changes like the wand). */
    private static MacroProgram published;
    /** Draw the selected actions in the world. */
    static boolean highlight = true;

    private EditorState() {}

    /** Session for the currently selected program, or null if none is selected. */
    static EditorSession current() {
        MacroProgram sel = Services.selected;
        if (sel == null) {
            session = null;
            return null;
        }
        if (session == null || !session.program().name().equals(sel.name())) {
            session = new EditorSession(sel);
            commands = new EditorCommands(session, name -> Services.library == null
                    ? java.util.Optional.empty() : Services.library.load(name));
        } else if (sel != published && sel != session.program()) {
            // Changed elsewhere (wand, library screen): keep it, as an undoable step.
            session.apply("Change made outside the editor", p -> sel);
        }
        published = session.program();
        return session;
    }

    /** After an edit: make it the selected program and save it. Returns an error text or null. */
    static String publish() {
        if (session == null) return null;
        MacroProgram p = session.program();
        String saveAs = commands.takeSaveAs();
        Services.selected = p;
        published = p;
        if (!session.dirty() && saveAs == null) return null;
        if (Services.library == null) return "Library not loaded: changes are only kept until the game closes";
        try {
            Services.library.save(p);
            session.markSaved();
            return null;
        } catch (Exception e) {
            LOG.warn("Editor could not save '{}'", p.name(), e);
            return "Could not save: " + e.getMessage();
        }
    }
}
