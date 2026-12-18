package com.my.movierecord.auth.exception;

/** 소셜 첫 가입 쿠키({@code SOCIAL_SIGNUP})가 없거나 만료되었거나 서명이 틀림. 400 {@code SOCIAL_SIGNUP_EXPIRED}. */
public class SocialSignupExpiredException extends RuntimeException {

    public SocialSignupExpiredException() {
        super("social signup cookie is missing, expired or invalid");
    }
}
