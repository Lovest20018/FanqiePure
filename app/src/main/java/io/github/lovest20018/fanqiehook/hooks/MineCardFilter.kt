package io.github.lovest20018.fanqiehook.hooks

import java.lang.reflect.Modifier

/** 仅处理展示参数。未命中时保留原对象，命中时只复制变化的响应和卡片。 */
internal class MineCardFilter(response: Class<*>, cell: Class<*>, type: Class<*>) {
    private class Model(val cls: Class<*>) {
        private val constructor = cls.getConstructor()
        private val fields = cls.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }

        init {
            // 只支持已核对的扁平 RPC 模型，不能丢掉新版本的父类状态或改写 final 字段。
            require(cls.superclass == Any::class.java && fields.all {
                Modifier.isPublic(it.modifiers) && !Modifier.isFinal(it.modifiers)
            })
        }

        fun copy(source: Any): Any = constructor.newInstance().also { target ->
            for (field in fields) field.set(target, field.get(source))
        }
    }

    private val responseModel = Model(response)
    private val cellModel = Model(cell)
    private val cells = requireNotNull(PurifyTargets.instanceField(response, "cellViewList", List::class.java))
    private val kind = requireNotNull(PurifyTargets.instanceField(cell, "myTabCellType", type))
    private val subTypes = requireNotNull(PurifyTargets.instanceField(cell, "myTabSubCell", List::class.java))
    private val subData = requireNotNull(PurifyTargets.instanceField(cell, "myTabSubCellData", List::class.java))

    init { require(type.isEnum) }

    private fun blocked(value: Any?): Boolean =
        kind.type.isInstance(value) && (value as Enum<*>).name in PROMOTIONS

    private fun blockedCell(value: Any?): Boolean =
        value?.javaClass == cellModel.cls && blocked(kind.get(value))

    private fun filterChildren(cell: Any): Any {
        val types = subTypes.get(cell) as? List<*>
        val data = subData.get(cell) as? List<*>
        val keptTypes = types?.filterNot(::blocked)
        val keptData = data?.filterNot(::blockedCell)
        if (types?.size == keptTypes?.size && data?.size == keptData?.size) return cell
        return cellModel.copy(cell).also {
            subTypes.set(it, keptTypes)
            subData.set(it, keptData)
        }
    }

    fun filter(response: Any?): Any? {
        if (response == null || response.javaClass != responseModel.cls) return response
        val original = cells.get(response) as? List<*> ?: return response
        val kept = ArrayList<Any?>(original.size)
        var changed = false
        for (cell in original) {
            if (blockedCell(cell)) {
                changed = true
                continue
            }
            val item = if (cell != null && cell.javaClass == cellModel.cls) filterChildren(cell) else cell
            if (item !== cell) changed = true
            kept.add(item)
        }
        return if (changed) responseModel.copy(response).also { cells.set(it, kept) } else response
    }

    private companion object {
        // 不调用宿主转换服务，未知类型、MyOrder（AdOrderItem）及创作中心均保留。
        val PROMOTIONS = setOf(
            "GoldBalance", "HongGuoCoin", "TTNovelCoin",
            "Ecommerce", "BookECommerce", "ECommerceBookChannel", "ECommerceCoupon",
            "DouyinWallet", "DouyinMonthlyPay", "FXJLoan",
            "GameCenter", "HongmanGameCenter", "MyMiniProgram", "ActivityCenter", "MemberCenter",
        )
    }
}
