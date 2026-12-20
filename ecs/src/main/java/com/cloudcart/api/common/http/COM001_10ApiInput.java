package com.cloudcart.api.common.http;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 業務APIの共通受付対象を指定する。<br>
 * 型引数がVoidなら本文なし、JsonNodeなら会員初期化用、それ以外は専用DTOとして解決する。
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface COM001_10ApiInput {}
