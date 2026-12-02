package com.powerdisplay.block;

public enum PeripheralType {
    KEYBOARD(true, false, "keyboard"),
    MOUSE(false, true, "mouse"),
    KEYBOARD_MOUSE(true, true, "keyboard_mouse");

    private final boolean hasKeyboard;
    private final boolean hasMouse;
    private final String id;

    PeripheralType(boolean hasKeyboard, boolean hasMouse, String id) {
        this.hasKeyboard = hasKeyboard;
        this.hasMouse = hasMouse;
        this.id = id;
    }

    public boolean hasKeyboard() {
        return hasKeyboard;
    }

    public boolean hasMouse() {
        return hasMouse;
    }

    public String getId() {
        return id;
    }
}
