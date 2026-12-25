package androidx.annotation

import kotlin.reflect.KClass

@Target(AnnotationTarget.FILE, AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
annotation class OptIn(vararg val markerClass: KClass<out Annotation>)
