package io.github.lovest20018.fanqiehook.hooks

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 对混淆后的成员做精确匹配。字段漂移或链接失败只影响当前目标。 */
internal object PurifyTargets {
    fun instanceField(owner: Class<*>?, name: String, type: Class<*>): Field? = runCatching {
        owner?.getDeclaredField(name)?.takeIf {
            !Modifier.isStatic(it.modifiers) && it.type == type
        }?.apply { isAccessible = true }
    }.getOrNull()

    /** 沿继承链查找指定名称和类型的实例字段，避免硬编码混淆基类名。 */
    fun findInstanceField(owner: Class<*>?, name: String, type: Class<*>): Field? {
        var cur = owner
        while (cur != null && cur != Any::class.java) {
            instanceField(cur, name, type)?.let { return it }
            cur = cur.superclass
        }
        return null
    }

    /** 查找类上唯一的指定类型实例字段，避免依赖混淆字段名。 */
    fun uniqueInstanceFieldOfType(owner: Class<*>?, type: Class<*>): Field? = runCatching {
        owner?.declaredFields
            ?.filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic && it.type == type }
            ?.singleOrNull()
            ?.apply { isAccessible = true }
    }.getOrNull()

    fun instanceMethod(
        owner: Class<*>, name: String, result: Class<*>, vararg params: Class<*>
    ): Method? = runCatching {
        owner.declaredMethods.singleOrNull {
            it.name == name && !it.isSynthetic && !Modifier.isStatic(it.modifiers) &&
                !Modifier.isAbstract(it.modifiers) && !Modifier.isNative(it.modifiers) &&
                it.returnType == result && it.parameterTypes.contentEquals(params)
        }?.apply { isAccessible = true }
    }.getOrNull()

    /** 不改变宿主缓存的列表，保留其他处理器的顺序、实例和重复项。 */
    fun withoutProcessors(original: List<*>, excluded: Set<Class<*>>): List<*> {
        if (original.none { it != null && it.javaClass in excluded }) return original
        return original.filterNot { it != null && it.javaClass in excluded }
    }
}
