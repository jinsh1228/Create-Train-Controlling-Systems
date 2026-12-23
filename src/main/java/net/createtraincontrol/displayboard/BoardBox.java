package net.createtraincontrol.displayboard;

/** A rectangle on a board, in blocks from the top-left corner. */
public record BoardBox(float x, float y, float w, float h) {
    public boolean contains(float px, float py) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    public float right() {
        return x + w;
    }

    public float bottom() {
        return y + h;
    }

    public float centerX() {
        return x + w / 2;
    }

    public float centerY() {
        return y + h / 2;
    }
}
