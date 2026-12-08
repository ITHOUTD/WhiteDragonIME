/*
 * 表达式求值器，基于 EvalEx 的旧包名 com.udojava.evalex 转写为 Kotlin。
 * 旧版 Maven 元数据标注 MIT。实际引用的版本和应保留的版权声明待核对。
 * 本地改动：以 ArrayStack + ShuntingYard + Tokenizer 的分层保留了 EvalEx 的 API 形状
 * （Expression / ExpressionBuilder / Functions / Operators），但只保留了数字键盘算式所需的部分：
 * 无变量注册、无自定义函数注册的外部入口。
 * 后续与上游比对时再逐条补全，不确定的条目宁可不写。
 */
@file:Suppress("unused")

package com.whale.ime.vendor.expression
