package com.whale.ime.ui.guard;

interface IImeGuardControl {
    boolean restoreOwnIme(boolean enableOwnIme) = 1;
    void destroy() = 16777114;
}
