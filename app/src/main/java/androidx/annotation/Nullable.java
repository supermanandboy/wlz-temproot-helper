package androidx.annotation;
import java.lang.annotation.*;
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.PARAMETER,ElementType.METHOD,ElementType.FIELD,ElementType.LOCAL_VARIABLE,ElementType.TYPE_USE})
public @interface Nullable {}
