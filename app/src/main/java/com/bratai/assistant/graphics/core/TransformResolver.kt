package com.bratai.assistant.graphics.core

/**
 * Resolves the logical scene hierarchy into world matrices.
 *
 * The input SceneNodes remain immutable. Missing parents, duplicate IDs and
 * hierarchy cycles are rejected rather than silently producing partial scenes.
 */
class TransformResolver {
    fun resolve(nodes: List<SceneNode>): Map<SceneObjectId, Matrix4x4> {
        val byId = LinkedHashMap<SceneObjectId, SceneNode>()
        nodes.forEach { node ->
            require(byId.put(node.id, node) == null) {
                "Duplicate scene object id: ${node.id.value}"
            }
        }

        val resolved = LinkedHashMap<SceneObjectId, Matrix4x4>()
        val visiting = HashSet<SceneObjectId>()

        fun resolveOne(id: SceneObjectId): Matrix4x4 {
            resolved[id]?.let { return it }
            val node = byId[id] ?: error("Unknown scene object: ${id.value}")
            check(visiting.add(id)) { "Scene hierarchy contains a cycle at: ${id.value}" }

            val local = Matrix4x4.fromTransform(node.localTransform)
            val world = node.parentId?.let { parentId ->
                require(byId.containsKey(parentId)) {
                    "Missing parent '${parentId.value}' for '${id.value}'"
                }
                resolveOne(parentId) * local
            } ?: local

            visiting.remove(id)
            resolved[id] = world
            return world
        }

        nodes.forEach { resolveOne(it.id) }
        return resolved.toMap()
    }
}
