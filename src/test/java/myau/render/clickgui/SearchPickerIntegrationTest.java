package myau.render.clickgui;

import myau.config.EntityTargets;
import myau.platform.Keyboard;
import org.junit.Test;
import static org.junit.Assert.*;

public class SearchPickerIntegrationTest {
    @Test public void escapeCommitsEntitySelectionAndCanClearTheLastSavedSelection() {
        var source=new EntityTargets();source.select("Zombie",true);
        source.condition("Zombie",new EntityTargets.Condition("Guard",true,false));
        var dialog=new EntityTargetsState(source);
        dialog.paste("Zombie");dialog.key('\0',Keyboard.KEY_SPACE);
        assertTrue(source.selected("Zombie"));assertFalse(dialog.draft().selected("Zombie"));
        dialog.key('\0',Keyboard.KEY_ESCAPE);
        assertTrue(dialog.saved());assertFalse(source.selected("Zombie"));
        assertEquals("Guard",source.condition("Zombie").name());
    }
    @Test public void untouchedEmptyEntityPickerDismissesAndTypingNeedsNoClick() {
        var source=new EntityTargets();var dialog=new EntityTargetsState(source);
        dialog.key('z',Keyboard.KEY_Z);assertTrue(dialog.rows().contains("Zombie"));
        assertFalse(dialog.rows().contains("Player"));dialog.key('\0',Keyboard.KEY_ESCAPE);
        assertTrue(dialog.finished());assertFalse(dialog.saved());assertEquals(0,source.selectedCount());
    }
    @Test public void conditionsSearchAndNameEditorKeepSeparateTextAndCommitOnEscape() {
        var dialog=new EntityConditionsState("Zombie",EntityTargets.Condition.EMPTY);
        dialog.paste("Name");dialog.key('\0',Keyboard.KEY_RETURN);assertTrue(dialog.focusName());
        dialog.paste("Guard");dialog.key('\0',Keyboard.KEY_RETURN);assertFalse(dialog.focusName());
        assertEquals("Name",dialog.picker().query());assertEquals("Guard",dialog.value().name());
        dialog.key('\0',Keyboard.KEY_ESCAPE);assertTrue(dialog.saved());assertTrue(dialog.closed());
    }
    @Test public void entityConditionsStayInTheParentDraftUntilItsEscape() {
        var source=new EntityTargets();source.select("Player",true);var dialog=new EntityTargetsState(source);
        dialog.key('\0',Keyboard.KEY_RIGHT);assertNotNull(dialog.conditions());
        dialog.paste("Attacked");dialog.key('\0',Keyboard.KEY_SPACE);dialog.key('\0',Keyboard.KEY_ESCAPE);
        assertNull(dialog.conditions());assertTrue(dialog.draft().condition("Player").attacked());
        assertFalse(source.condition("Player").attacked());dialog.key('\0',Keyboard.KEY_ESCAPE);
        assertTrue(source.condition("Player").attacked());
    }
}
