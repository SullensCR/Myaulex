/*
 * Copyright (c) 2002-2008 LWJGL Project
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 * * Redistributions of source code must retain the above copyright
 *   notice, this list of conditions and the following disclaimer.
 *
 * * Redistributions in binary form must reproduce the above copyright
 *   notice, this list of conditions and the following disclaimer in the
 *   documentation and/or other materials provided with the distribution.
 *
 * * Neither the name of 'LWJGL' nor the names of
 *   its contributors may be used to endorse or promote products derived
 *   from this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 * TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 * PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package myau.platform;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import static org.lwjgl.glfw.GLFW.*;

/** GLFW input translated to the existing saved Minecraft key-code convention. */
public final class Keyboard {
    public static final int KEYBOARD_SIZE = 256;
    public static final int KEY_NONE = 0x00;
    public static final int KEY_ESCAPE = 0x01;
    public static final int KEY_1 = 0x02;
    public static final int KEY_2 = 0x03;
    public static final int KEY_3 = 0x04;
    public static final int KEY_4 = 0x05;
    public static final int KEY_5 = 0x06;
    public static final int KEY_6 = 0x07;
    public static final int KEY_7 = 0x08;
    public static final int KEY_8 = 0x09;
    public static final int KEY_9 = 0x0A;
    public static final int KEY_0 = 0x0B;
    public static final int KEY_MINUS = 0x0C;
    public static final int KEY_EQUALS = 0x0D;
    public static final int KEY_BACK = 0x0E;
    public static final int KEY_TAB = 0x0F;
    public static final int KEY_Q = 0x10;
    public static final int KEY_W = 0x11;
    public static final int KEY_E = 0x12;
    public static final int KEY_R = 0x13;
    public static final int KEY_T = 0x14;
    public static final int KEY_Y = 0x15;
    public static final int KEY_U = 0x16;
    public static final int KEY_I = 0x17;
    public static final int KEY_O = 0x18;
    public static final int KEY_P = 0x19;
    public static final int KEY_LBRACKET = 0x1A;
    public static final int KEY_RBRACKET = 0x1B;
    public static final int KEY_RETURN = 0x1C;
    public static final int KEY_LCONTROL = 0x1D;
    public static final int KEY_A = 0x1E;
    public static final int KEY_S = 0x1F;
    public static final int KEY_D = 0x20;
    public static final int KEY_F = 0x21;
    public static final int KEY_G = 0x22;
    public static final int KEY_H = 0x23;
    public static final int KEY_J = 0x24;
    public static final int KEY_K = 0x25;
    public static final int KEY_L = 0x26;
    public static final int KEY_SEMICOLON = 0x27;
    public static final int KEY_APOSTROPHE = 0x28;
    public static final int KEY_GRAVE = 0x29;
    public static final int KEY_LSHIFT = 0x2A;
    public static final int KEY_BACKSLASH = 0x2B;
    public static final int KEY_Z = 0x2C;
    public static final int KEY_X = 0x2D;
    public static final int KEY_C = 0x2E;
    public static final int KEY_V = 0x2F;
    public static final int KEY_B = 0x30;
    public static final int KEY_N = 0x31;
    public static final int KEY_M = 0x32;
    public static final int KEY_COMMA = 0x33;
    public static final int KEY_PERIOD = 0x34;
    public static final int KEY_SLASH = 0x35;
    public static final int KEY_RSHIFT = 0x36;
    public static final int KEY_MULTIPLY = 0x37;
    public static final int KEY_LMENU = 0x38;
    public static final int KEY_SPACE = 0x39;
    public static final int KEY_CAPITAL = 0x3A;
    public static final int KEY_F1 = 0x3B;
    public static final int KEY_F2 = 0x3C;
    public static final int KEY_F3 = 0x3D;
    public static final int KEY_F4 = 0x3E;
    public static final int KEY_F5 = 0x3F;
    public static final int KEY_F6 = 0x40;
    public static final int KEY_F7 = 0x41;
    public static final int KEY_F8 = 0x42;
    public static final int KEY_F9 = 0x43;
    public static final int KEY_F10 = 0x44;
    public static final int KEY_NUMLOCK = 0x45;
    public static final int KEY_SCROLL = 0x46;
    public static final int KEY_NUMPAD7 = 0x47;
    public static final int KEY_NUMPAD8 = 0x48;
    public static final int KEY_NUMPAD9 = 0x49;
    public static final int KEY_SUBTRACT = 0x4A;
    public static final int KEY_NUMPAD4 = 0x4B;
    public static final int KEY_NUMPAD5 = 0x4C;
    public static final int KEY_NUMPAD6 = 0x4D;
    public static final int KEY_ADD = 0x4E;
    public static final int KEY_NUMPAD1 = 0x4F;
    public static final int KEY_NUMPAD2 = 0x50;
    public static final int KEY_NUMPAD3 = 0x51;
    public static final int KEY_NUMPAD0 = 0x52;
    public static final int KEY_DECIMAL = 0x53;
    public static final int KEY_F11 = 0x57;
    public static final int KEY_F12 = 0x58;
    public static final int KEY_F13 = 0x64;
    public static final int KEY_F14 = 0x65;
    public static final int KEY_F15 = 0x66;
    public static final int KEY_F16 = 0x67;
    public static final int KEY_F17 = 0x68;
    public static final int KEY_F18 = 0x69;
    public static final int KEY_KANA = 0x70;
    public static final int KEY_F19 = 0x71;
    public static final int KEY_CONVERT = 0x79;
    public static final int KEY_NOCONVERT = 0x7B;
    public static final int KEY_YEN = 0x7D;
    public static final int KEY_NUMPADEQUALS = 0x8D;
    public static final int KEY_CIRCUMFLEX = 0x90;
    public static final int KEY_AT = 0x91;
    public static final int KEY_COLON = 0x92;
    public static final int KEY_UNDERLINE = 0x93;
    public static final int KEY_KANJI = 0x94;
    public static final int KEY_STOP = 0x95;
    public static final int KEY_AX = 0x96;
    public static final int KEY_UNLABELED = 0x97;
    public static final int KEY_NUMPADENTER = 0x9C;
    public static final int KEY_RCONTROL = 0x9D;
    public static final int KEY_SECTION = 0xA7;
    public static final int KEY_NUMPADCOMMA = 0xB3;
    public static final int KEY_DIVIDE = 0xB5;
    public static final int KEY_SYSRQ = 0xB7;
    public static final int KEY_RMENU = 0xB8;
    public static final int KEY_FUNCTION = 0xC4;
    public static final int KEY_PAUSE = 0xC5;
    public static final int KEY_HOME = 0xC7;
    public static final int KEY_UP = 0xC8;
    public static final int KEY_PRIOR = 0xC9;
    public static final int KEY_LEFT = 0xCB;
    public static final int KEY_RIGHT = 0xCD;
    public static final int KEY_END = 0xCF;
    public static final int KEY_DOWN = 0xD0;
    public static final int KEY_NEXT = 0xD1;
    public static final int KEY_INSERT = 0xD2;
    public static final int KEY_DELETE = 0xD3;
    public static final int KEY_CLEAR = 0xDA;
    public static final int KEY_LMETA = 0xDB;
    public static final int KEY_RMETA = 0xDC;
    public static final int KEY_APPS = 0xDD;
    public static final int KEY_POWER = 0xDE;
    public static final int KEY_SLEEP = 0xDF;
    private static final String[] names = new String[KEYBOARD_SIZE];
    private static final int[] mapping = new int[GLFW_KEY_LAST + 1];
    private static final boolean[] down = new boolean[KEYBOARD_SIZE];
    private static final boolean[] eventDown = new boolean[KEYBOARD_SIZE];
    private static final ArrayDeque<Event> events = new ArrayDeque<>();
    private static final Map<Integer,Boolean> characterDown=new HashMap<>(), characterEventDown=new HashMap<>();
    private static final Map<Integer,List<Integer>> unknownBindings=new HashMap<>();
    private static int lastScan=-1;
    private static boolean unknownPressed;
    private static Event current;
    private static boolean repeatEnabled;
    private static boolean lastRepeat;
    private record Event(int key, char character, boolean pressed, boolean repeat, boolean text) {}
    static {
        names[KEY_NONE] = "NONE";
        names[KEY_ESCAPE] = "ESCAPE";
        mapping[GLFW_KEY_ESCAPE] = KEY_ESCAPE;
        names[KEY_1] = "1";
        mapping[GLFW_KEY_1] = KEY_1;
        names[KEY_2] = "2";
        mapping[GLFW_KEY_2] = KEY_2;
        names[KEY_3] = "3";
        mapping[GLFW_KEY_3] = KEY_3;
        names[KEY_4] = "4";
        mapping[GLFW_KEY_4] = KEY_4;
        names[KEY_5] = "5";
        mapping[GLFW_KEY_5] = KEY_5;
        names[KEY_6] = "6";
        mapping[GLFW_KEY_6] = KEY_6;
        names[KEY_7] = "7";
        mapping[GLFW_KEY_7] = KEY_7;
        names[KEY_8] = "8";
        mapping[GLFW_KEY_8] = KEY_8;
        names[KEY_9] = "9";
        mapping[GLFW_KEY_9] = KEY_9;
        names[KEY_0] = "0";
        mapping[GLFW_KEY_0] = KEY_0;
        names[KEY_MINUS] = "MINUS";
        mapping[GLFW_KEY_MINUS] = KEY_MINUS;
        names[KEY_EQUALS] = "EQUALS";
        mapping[GLFW_KEY_EQUAL] = KEY_EQUALS;
        names[KEY_BACK] = "BACK";
        mapping[GLFW_KEY_BACKSPACE] = KEY_BACK;
        names[KEY_TAB] = "TAB";
        mapping[GLFW_KEY_TAB] = KEY_TAB;
        names[KEY_Q] = "Q";
        mapping[GLFW_KEY_Q] = KEY_Q;
        names[KEY_W] = "W";
        mapping[GLFW_KEY_W] = KEY_W;
        names[KEY_E] = "E";
        mapping[GLFW_KEY_E] = KEY_E;
        names[KEY_R] = "R";
        mapping[GLFW_KEY_R] = KEY_R;
        names[KEY_T] = "T";
        mapping[GLFW_KEY_T] = KEY_T;
        names[KEY_Y] = "Y";
        mapping[GLFW_KEY_Y] = KEY_Y;
        names[KEY_U] = "U";
        mapping[GLFW_KEY_U] = KEY_U;
        names[KEY_I] = "I";
        mapping[GLFW_KEY_I] = KEY_I;
        names[KEY_O] = "O";
        mapping[GLFW_KEY_O] = KEY_O;
        names[KEY_P] = "P";
        mapping[GLFW_KEY_P] = KEY_P;
        names[KEY_LBRACKET] = "LBRACKET";
        mapping[GLFW_KEY_LEFT_BRACKET] = KEY_LBRACKET;
        names[KEY_RBRACKET] = "RBRACKET";
        mapping[GLFW_KEY_RIGHT_BRACKET] = KEY_RBRACKET;
        names[KEY_RETURN] = "RETURN";
        mapping[GLFW_KEY_ENTER] = KEY_RETURN;
        names[KEY_LCONTROL] = "LCONTROL";
        mapping[GLFW_KEY_LEFT_CONTROL] = KEY_LCONTROL;
        names[KEY_A] = "A";
        mapping[GLFW_KEY_A] = KEY_A;
        names[KEY_S] = "S";
        mapping[GLFW_KEY_S] = KEY_S;
        names[KEY_D] = "D";
        mapping[GLFW_KEY_D] = KEY_D;
        names[KEY_F] = "F";
        mapping[GLFW_KEY_F] = KEY_F;
        names[KEY_G] = "G";
        mapping[GLFW_KEY_G] = KEY_G;
        names[KEY_H] = "H";
        mapping[GLFW_KEY_H] = KEY_H;
        names[KEY_J] = "J";
        mapping[GLFW_KEY_J] = KEY_J;
        names[KEY_K] = "K";
        mapping[GLFW_KEY_K] = KEY_K;
        names[KEY_L] = "L";
        mapping[GLFW_KEY_L] = KEY_L;
        names[KEY_SEMICOLON] = "SEMICOLON";
        mapping[GLFW_KEY_SEMICOLON] = KEY_SEMICOLON;
        names[KEY_APOSTROPHE] = "APOSTROPHE";
        mapping[GLFW_KEY_APOSTROPHE] = KEY_APOSTROPHE;
        names[KEY_GRAVE] = "GRAVE";
        mapping[GLFW_KEY_GRAVE_ACCENT] = KEY_GRAVE;
        names[KEY_LSHIFT] = "LSHIFT";
        mapping[GLFW_KEY_LEFT_SHIFT] = KEY_LSHIFT;
        names[KEY_BACKSLASH] = "BACKSLASH";
        mapping[GLFW_KEY_BACKSLASH] = KEY_BACKSLASH;
        names[KEY_Z] = "Z";
        mapping[GLFW_KEY_Z] = KEY_Z;
        names[KEY_X] = "X";
        mapping[GLFW_KEY_X] = KEY_X;
        names[KEY_C] = "C";
        mapping[GLFW_KEY_C] = KEY_C;
        names[KEY_V] = "V";
        mapping[GLFW_KEY_V] = KEY_V;
        names[KEY_B] = "B";
        mapping[GLFW_KEY_B] = KEY_B;
        names[KEY_N] = "N";
        mapping[GLFW_KEY_N] = KEY_N;
        names[KEY_M] = "M";
        mapping[GLFW_KEY_M] = KEY_M;
        names[KEY_COMMA] = "COMMA";
        mapping[GLFW_KEY_COMMA] = KEY_COMMA;
        names[KEY_PERIOD] = "PERIOD";
        mapping[GLFW_KEY_PERIOD] = KEY_PERIOD;
        names[KEY_SLASH] = "SLASH";
        mapping[GLFW_KEY_SLASH] = KEY_SLASH;
        names[KEY_RSHIFT] = "RSHIFT";
        mapping[GLFW_KEY_RIGHT_SHIFT] = KEY_RSHIFT;
        names[KEY_MULTIPLY] = "MULTIPLY";
        mapping[GLFW_KEY_KP_MULTIPLY] = KEY_MULTIPLY;
        names[KEY_LMENU] = "LMENU";
        mapping[GLFW_KEY_LEFT_ALT] = KEY_LMENU;
        names[KEY_SPACE] = "SPACE";
        mapping[GLFW_KEY_SPACE] = KEY_SPACE;
        names[KEY_CAPITAL] = "CAPITAL";
        mapping[GLFW_KEY_CAPS_LOCK] = KEY_CAPITAL;
        names[KEY_F1] = "F1";
        mapping[GLFW_KEY_F1] = KEY_F1;
        names[KEY_F2] = "F2";
        mapping[GLFW_KEY_F2] = KEY_F2;
        names[KEY_F3] = "F3";
        mapping[GLFW_KEY_F3] = KEY_F3;
        names[KEY_F4] = "F4";
        mapping[GLFW_KEY_F4] = KEY_F4;
        names[KEY_F5] = "F5";
        mapping[GLFW_KEY_F5] = KEY_F5;
        names[KEY_F6] = "F6";
        mapping[GLFW_KEY_F6] = KEY_F6;
        names[KEY_F7] = "F7";
        mapping[GLFW_KEY_F7] = KEY_F7;
        names[KEY_F8] = "F8";
        mapping[GLFW_KEY_F8] = KEY_F8;
        names[KEY_F9] = "F9";
        mapping[GLFW_KEY_F9] = KEY_F9;
        names[KEY_F10] = "F10";
        mapping[GLFW_KEY_F10] = KEY_F10;
        names[KEY_NUMLOCK] = "NUMLOCK";
        mapping[GLFW_KEY_NUM_LOCK] = KEY_NUMLOCK;
        names[KEY_SCROLL] = "SCROLL";
        mapping[GLFW_KEY_SCROLL_LOCK] = KEY_SCROLL;
        names[KEY_NUMPAD7] = "NUMPAD7";
        mapping[GLFW_KEY_KP_7] = KEY_NUMPAD7;
        names[KEY_NUMPAD8] = "NUMPAD8";
        mapping[GLFW_KEY_KP_8] = KEY_NUMPAD8;
        names[KEY_NUMPAD9] = "NUMPAD9";
        mapping[GLFW_KEY_KP_9] = KEY_NUMPAD9;
        names[KEY_SUBTRACT] = "SUBTRACT";
        mapping[GLFW_KEY_KP_SUBTRACT] = KEY_SUBTRACT;
        names[KEY_NUMPAD4] = "NUMPAD4";
        mapping[GLFW_KEY_KP_4] = KEY_NUMPAD4;
        names[KEY_NUMPAD5] = "NUMPAD5";
        mapping[GLFW_KEY_KP_5] = KEY_NUMPAD5;
        names[KEY_NUMPAD6] = "NUMPAD6";
        mapping[GLFW_KEY_KP_6] = KEY_NUMPAD6;
        names[KEY_ADD] = "ADD";
        mapping[GLFW_KEY_KP_ADD] = KEY_ADD;
        names[KEY_NUMPAD1] = "NUMPAD1";
        mapping[GLFW_KEY_KP_1] = KEY_NUMPAD1;
        names[KEY_NUMPAD2] = "NUMPAD2";
        mapping[GLFW_KEY_KP_2] = KEY_NUMPAD2;
        names[KEY_NUMPAD3] = "NUMPAD3";
        mapping[GLFW_KEY_KP_3] = KEY_NUMPAD3;
        names[KEY_NUMPAD0] = "NUMPAD0";
        mapping[GLFW_KEY_KP_0] = KEY_NUMPAD0;
        names[KEY_DECIMAL] = "DECIMAL";
        mapping[GLFW_KEY_KP_DECIMAL] = KEY_DECIMAL;
        names[KEY_F11] = "F11";
        mapping[GLFW_KEY_F11] = KEY_F11;
        names[KEY_F12] = "F12";
        mapping[GLFW_KEY_F12] = KEY_F12;
        names[KEY_F13] = "F13";
        mapping[GLFW_KEY_F13] = KEY_F13;
        names[KEY_F14] = "F14";
        mapping[GLFW_KEY_F14] = KEY_F14;
        names[KEY_F15] = "F15";
        mapping[GLFW_KEY_F15] = KEY_F15;
        names[KEY_F16] = "F16";
        mapping[GLFW_KEY_F16] = KEY_F16;
        names[KEY_F17] = "F17";
        mapping[GLFW_KEY_F17] = KEY_F17;
        names[KEY_F18] = "F18";
        mapping[GLFW_KEY_F18] = KEY_F18;
        names[KEY_KANA] = "KANA";
        names[KEY_F19] = "F19";
        mapping[GLFW_KEY_F19] = KEY_F19;
        names[KEY_CONVERT] = "CONVERT";
        names[KEY_NOCONVERT] = "NOCONVERT";
        names[KEY_YEN] = "YEN";
        names[KEY_NUMPADEQUALS] = "NUMPADEQUALS";
        mapping[GLFW_KEY_KP_EQUAL] = KEY_NUMPADEQUALS;
        names[KEY_CIRCUMFLEX] = "CIRCUMFLEX";
        names[KEY_AT] = "AT";
        names[KEY_COLON] = "COLON";
        names[KEY_UNDERLINE] = "UNDERLINE";
        names[KEY_KANJI] = "KANJI";
        names[KEY_STOP] = "STOP";
        names[KEY_AX] = "AX";
        names[KEY_UNLABELED] = "UNLABELED";
        mapping[GLFW_KEY_WORLD_2] = KEY_UNLABELED;
        names[KEY_NUMPADENTER] = "NUMPADENTER";
        mapping[GLFW_KEY_KP_ENTER] = KEY_NUMPADENTER;
        names[KEY_RCONTROL] = "RCONTROL";
        mapping[GLFW_KEY_RIGHT_CONTROL] = KEY_RCONTROL;
        names[KEY_SECTION] = "SECTION";
        mapping[GLFW_KEY_WORLD_1] = KEY_SECTION;
        names[KEY_NUMPADCOMMA] = "NUMPADCOMMA";
        names[KEY_DIVIDE] = "DIVIDE";
        mapping[GLFW_KEY_KP_DIVIDE] = KEY_DIVIDE;
        names[KEY_SYSRQ] = "SYSRQ";
        mapping[GLFW_KEY_PRINT_SCREEN] = KEY_SYSRQ;
        names[KEY_RMENU] = "RMENU";
        mapping[GLFW_KEY_RIGHT_ALT] = KEY_RMENU;
        names[KEY_FUNCTION] = "FUNCTION";
        names[KEY_PAUSE] = "PAUSE";
        mapping[GLFW_KEY_PAUSE] = KEY_PAUSE;
        names[KEY_HOME] = "HOME";
        mapping[GLFW_KEY_HOME] = KEY_HOME;
        names[KEY_UP] = "UP";
        mapping[GLFW_KEY_UP] = KEY_UP;
        names[KEY_PRIOR] = "PRIOR";
        mapping[GLFW_KEY_PAGE_UP] = KEY_PRIOR;
        names[KEY_LEFT] = "LEFT";
        mapping[GLFW_KEY_LEFT] = KEY_LEFT;
        names[KEY_RIGHT] = "RIGHT";
        mapping[GLFW_KEY_RIGHT] = KEY_RIGHT;
        names[KEY_END] = "END";
        mapping[GLFW_KEY_END] = KEY_END;
        names[KEY_DOWN] = "DOWN";
        mapping[GLFW_KEY_DOWN] = KEY_DOWN;
        names[KEY_NEXT] = "NEXT";
        mapping[GLFW_KEY_PAGE_DOWN] = KEY_NEXT;
        names[KEY_INSERT] = "INSERT";
        mapping[GLFW_KEY_INSERT] = KEY_INSERT;
        names[KEY_DELETE] = "DELETE";
        mapping[GLFW_KEY_DELETE] = KEY_DELETE;
        names[KEY_CLEAR] = "CLEAR";
        names[KEY_LMETA] = "LMETA";
        mapping[GLFW_KEY_LEFT_SUPER] = KEY_LMETA;
        names[KEY_RMETA] = "RMETA";
        mapping[GLFW_KEY_RIGHT_SUPER] = KEY_RMETA;
        names[KEY_APPS] = "APPS";
        mapping[GLFW_KEY_MENU] = KEY_APPS;
        names[KEY_POWER] = "POWER";
        names[KEY_SLEEP] = "SLEEP";
    }
    private Keyboard() {}
    public static boolean isCreated() { return Display.isCreated(); }
    public static String getKeyName(int code) { return code >= 0 && code < names.length ? names[code] : null; }
    public static int getKeyIndex(String name) {
        if (name == null) return 0;
        name = name.toUpperCase(Locale.ROOT);
        if (name.equals("LWIN")) name = "LMETA";
        if (name.equals("RWIN")) name = "RMETA";
        for (int i=0;i<names.length;i++) if (name.equals(names[i])) return i;
        return 0;
    }
    public static int legacyKey(int glfwKey) { return glfwKey >= 0 && glfwKey < mapping.length ? mapping[glfwKey] : 0; }
    public static boolean isKeyDown(int code) {
        if(code>=KEYBOARD_SIZE) return (current==null?characterDown:characterEventDown).getOrDefault(code,false);
        return code>0 && (current==null?down[code]:eventDown[code]);
    }
    public static void enableRepeatEvents(boolean enabled) { repeatEnabled=enabled; }
    public static void keyEvent(int key,int action) { keyEvent(key,key,action); }
    public static void keyEvent(int key,int scancode,int action) {
        int legacy=legacyKey(key);
        lastScan=scancode; lastRepeat=action==GLFW_REPEAT;
        unknownPressed=legacy==0 && action!=GLFW_RELEASE && scancode>=0;
        if(legacy==0) {
            if(action==GLFW_RELEASE) {
                List<Integer> codes=unknownBindings.remove(scancode);
                if(codes!=null) for(int code:codes) {
                    characterDown.remove(code);
                    events.add(new Event(code,'\0',false,false,false));
                }
            }
            return;
        }
        down[legacy]=action!=GLFW_RELEASE;
        if(lastRepeat && !repeatEnabled) return;
        events.add(new Event(legacy,'\0',action!=GLFW_RELEASE,lastRepeat,false));
    }
    public static void characterEvent(int codePoint) {
        if(!Character.isValidCodePoint(codePoint) || (lastRepeat && !repeatEnabled)) return;
        for(char character:Character.toChars(codePoint)) {
            int binding=unknownPressed?character+256:0;
            if(binding!=0) {
                List<Integer> codes=unknownBindings.computeIfAbsent(lastScan,ignored->new ArrayList<>());
                if(!codes.contains(binding)) codes.add(binding);
                characterDown.put(binding,true);
            }
            events.add(new Event(binding,character,true,lastRepeat,true));
        }
    }
    public static boolean next() {
        current=events.poll();
        if(current!=null && current.key>0) {
            if(current.key<KEYBOARD_SIZE) eventDown[current.key]=current.pressed;
            else if(current.pressed) characterEventDown.put(current.key,true);
            else characterEventDown.remove(current.key);
        }
        return current!=null;
    }
    public static int getEventKey() { return current==null?0:current.key; }
    public static char getEventCharacter() { return current==null?'\0':current.character; }
    public static boolean getEventKeyState() { return current!=null && current.pressed; }
    public static boolean isRepeatEvent() { return current!=null && current.repeat; }
    public static boolean isTextEvent() { return current!=null && current.text; }
    public static void discardLeadingTextEvents() { while(!events.isEmpty() && events.peek().text) events.remove(); }
    public static void reset() {
        Arrays.fill(down,false);Arrays.fill(eventDown,false);events.clear();current=null;lastRepeat=false;
        characterDown.clear();characterEventDown.clear();unknownBindings.clear();lastScan=-1;unknownPressed=false;
    }
}
