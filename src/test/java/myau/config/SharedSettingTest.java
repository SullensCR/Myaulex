package myau.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.List;
import myau.module.Module;
import org.junit.Test;
import static org.junit.Assert.*;

public class SharedSettingTest {
    private final ClientSettings client = new ClientSettings();
    private final SharedSetting<Boolean> parent = ClientSettings.ALLOW_MODULES_ON_OVERLAYS;
    private final SharedSetting<Boolean> child = SharedSetting.bool("child", "Child", c -> true, List.of(parent));

    @Test public void falseOverridesAndDisablingOverrideResumeLiveInheritance() {
        var values=new SettingOverrides();
        assertFalse(parent.effective(client,values));
        client.allowModulesOnOverlays.setValue(true);
        assertTrue(parent.effective(client,values));
        values.set(parent,false);
        assertFalse(parent.effective(client,values));
        values.inherit(parent);
        assertTrue(parent.effective(client,values));
    }

    @Test public void dependenciesUseResolvedParentsAndRetainChildren() {
        var values=new SettingOverrides();
        values.set(child,true);
        assertFalse(child.available(client,values));
        assertFalse(child.effective(client,values));
        assertTrue(values.value(child));
        values.set(parent,true);
        assertTrue(child.effective(client,values));
        values.set(parent,false);
        assertFalse(child.effective(client,values));
        values.inherit(parent);
        client.allowModulesOnOverlays.setValue(true);
        assertTrue(child.effective(client,values));
    }

    @Test public void explicitZeroAndEmptyListsAreNotInheritance() {
        var number=new SharedSetting<>("number","Number",c->7,json->json.getAsBigDecimal().intValueExact(),
                JsonPrimitive::new,0,List.of());
        var list=new SharedSetting<List<String>>("list","List",c->List.of("zombie"),json->{
            var result=new java.util.ArrayList<String>();
            for(var value:json.getAsJsonArray()) result.add(value.getAsString());
            return List.copyOf(result);
        },values->{var result=new JsonArray();values.forEach(result::add);return result;},List.of(),List.of());
        var values=new SettingOverrides();values.set(number,0);values.set(list,List.of());
        assertEquals(Integer.valueOf(0),number.effective(client,values));
        assertTrue(list.effective(client,values).isEmpty());
        values.inherit(list);
        assertEquals(List.of("zombie"),list.effective(client,values));
    }

    @Test public void snapshotsAreIndependentAndUnknownFieldsSurvive() {
        var json=new JsonObject();json.addProperty(parent.name(),false);json.addProperty("future",17);
        var values=SettingOverrides.read(json,List.of(parent));
        var draft=values.copy();draft.set(parent,true);
        assertFalse(values.value(parent));
        var output=new JsonObject();output.addProperty(parent.name(),true);output.addProperty("sibling",9);
        values.inherit(parent);values.write(output,List.of(parent));
        assertFalse(output.has(parent.name()));assertEquals(17,output.get("future").getAsInt());
        assertEquals(9,output.get("sibling").getAsInt());
    }

    @Test public void malformedKnownValueIsRejected() {
        for(String invalid:List.of("\"false\"","0","null","[]","{}")) {
            var json=com.google.gson.JsonParser.parseString("{\""+parent.name()+"\":"+invalid+"}").getAsJsonObject();
            assertThrows(IllegalArgumentException.class,()->SettingOverrides.read(json,List.of(parent)));
        }
    }

    @Test public void negativeAndValueDependenciesUseEffectiveParents() {
        var raycast=SharedSetting.bool("raycast","Raycast",c->true,List.of(parent));
        var through=SharedSetting.bool("through","Through",c->true,List.of()).requiring(raycast,value->!value);
        var values=new SettingOverrides();values.set(raycast,false);values.set(through,true);
        assertFalse(through.available(client,values));
        values.set(parent,true);
        assertTrue(through.effective(client,values));
        values.set(raycast,true);
        assertFalse(through.effective(client,values));assertTrue(values.value(through));
        values.set(raycast,false);
        assertTrue(through.effective(client,values));

        var name=new SharedSetting<>("name","Name",c->"zombie",json->{
            if(!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) throw new IllegalArgumentException();
            return json.getAsString();
        },JsonPrimitive::new,"",List.of());
        var associated=SharedSetting.bool("associated","Associated",c->true,List.of()).requiring(name,value->!value.isEmpty());
        values.set(associated,true);values.set(name,"");
        assertFalse(associated.available(client,values));assertEquals("",values.value(name));
        values.set(name,"zombie");assertTrue(associated.effective(client,values));
        assertEquals(List.of(name),associated.parents());
    }

    @Test public void dependencySnapshotsRetainInactiveValuesWithoutSharingEncodedState() {
        var values=new SettingOverrides();values.set(child,true);
        var inactive=child.snapshot(client,values);
        assertFalse(inactive.available());assertFalse(inactive.value().getAsBoolean());
        values.set(parent,true);
        var active=child.snapshot(client,values);
        assertTrue(active.available());assertTrue(active.value().getAsBoolean());
        assertNotEquals(inactive,active);assertTrue(values.value(child));
    }

    @Test public void capabilitiesAreExplicitAndParentsMustBeRegisteredFirst() {
        class Fixture extends Module {
            Fixture() {super("Unlisted feature",false);}
            void register(SharedSetting<?> setting) {useClientSettings(setting);}
        }
        var fixture=new Fixture();
        assertEquals(List.of(parent),fixture.sharedSettings());
        fixture.register(child);
        assertThrows(IllegalArgumentException.class,()->fixture.register(child));
        var unrelated=SharedSetting.bool("other","Other",c->true,List.of());
        var dependent=SharedSetting.bool("dependent","Dependent",c->true,List.of(unrelated));
        assertThrows(IllegalArgumentException.class,()->fixture.register(dependent));
        var values=fixture.sharedOverrides();values.set(parent,true);fixture.setSharedOverrides(values);
        values.set(parent,false);
        assertTrue(parent.effective(client,fixture));
        assertTrue(unrelated.effective(client,fixture));
    }
}
