package net.createtraincontrol.compat.display;

/** One measurement for a display link; a maximum of 0 means the value has no meaningful scale. */
public record Reading(double value, double maximum) { }
