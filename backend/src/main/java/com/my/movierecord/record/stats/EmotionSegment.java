package com.my.movierecord.record.stats;

import com.my.movierecord.record.enums.Emotion;

public record EmotionSegment(Emotion emotion, String code, String label, long count, int percent, int offset) {}
