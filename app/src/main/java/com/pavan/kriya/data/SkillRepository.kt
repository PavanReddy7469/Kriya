package com.pavan.kriya.data

import android.content.Context
import android.util.Log
import com.pavan.kriya.agent.TaskIntent
import com.pavan.kriya.agent.TaskPlanner
import kotlinx.coroutines.flow.Flow

data class MatchedSkill(
    val skill: SkillEntity,
    val resolvedScript: String
)

/**
 * Local Room-backed skill memory. Normalizes search/variable parts into `{query}`
 * so recurring tasks across any app run immediately without an LLM planner call.
 */
class SkillRepository(private val context: Context) {

    private val dao = KriyaDatabase.getInstance(context).skillDao()
    private val appResolver = AppResolver(context)

    fun observeAll(): Flow<List<SkillEntity>> = dao.observeAll()

    suspend fun deleteSkill(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }

    suspend fun saveCustomSkill(namePattern: String, stepsScript: String) {
        val app = appResolver.findMentionedAppInTask(namePattern)
            ?: appResolver.findMentionedAppInTask(stepsScript)
        val intent = TaskPlanner.classifyIntent(namePattern).name
        val entity = SkillEntity(
            appLabel = app?.label ?: "General",
            appPackage = app?.packageName ?: "",
            intent = intent,
            pattern = namePattern.trim().lowercase(),
            stepsScript = stepsScript.trim()
        )
        dao.insert(entity)
        Log.i(TAG, "Saved taught skill: intent=$intent pattern=\"${entity.pattern}\" script=\"${entity.stepsScript}\"")
    }

    suspend fun saveFromSuccessfulTask(task: String, executedScript: String) {
        val app = appResolver.findMentionedAppInTask(task)
            ?: appResolver.findMentionedAppInTask(executedScript)
        val intent = TaskPlanner.classifyIntent(task).name
        val extractedQuery = TaskPlanner.extractSearchQueryFromTask(task)
        val normalizedPattern = normalizePattern(task, extractedQuery)
        val normalizedScript = if (!extractedQuery.isNullOrBlank()) {
            executedScript.replace(extractedQuery, QUERY_PLACEHOLDER, ignoreCase = true)
        } else {
            executedScript
        }

        val existing = dao.getAll().firstOrNull {
            it.pattern == normalizedPattern &&
                it.appPackage == (app?.packageName ?: "") &&
                it.intent == intent
        }
        if (existing != null) return

        val entity = SkillEntity(
            appLabel = app?.label ?: "General",
            appPackage = app?.packageName ?: "",
            intent = intent,
            pattern = normalizedPattern,
            stepsScript = normalizedScript
        )
        dao.insert(entity)
        Log.i(TAG, "Saved learned skill: app=${entity.appLabel} intent=$intent pattern=\"${entity.pattern}\" script=\"${entity.stepsScript}\"")
    }

    suspend fun findMatchingSkill(task: String): MatchedSkill? {
        val skills = dao.getAll()
        if (skills.isEmpty()) return null

        val taskApp = appResolver.findMentionedAppInTask(task)
        val taskIntent = TaskPlanner.classifyIntent(task)
        val taskQuery = TaskPlanner.extractSearchQueryFromTask(task)
        val normalizedTask = normalizePattern(task, taskQuery)

        for (skill in skills) {
            val sameApp = skill.appPackage.isEmpty() ||
                taskApp == null ||
                skill.appPackage.equals(taskApp.packageName, ignoreCase = true)
            if (!sameApp) continue

            // Never reuse a SEARCH_SPECIFIC skill for PLAY_GENERIC or OPEN_ONLY (and require matching intent)
            if (skill.intent.isNotEmpty() && skill.intent != taskIntent.name) {
                continue
            }
            if ((taskIntent == TaskIntent.PLAY_GENERIC || taskIntent == TaskIntent.OPEN_ONLY) &&
                skill.stepsScript.contains("tap Search", ignoreCase = true)
            ) {
                continue
            }

            if (skill.pattern == normalizedTask ||
                isSimilarPattern(skill.pattern, normalizedTask)
            ) {
                val resolvedScript = if (skill.stepsScript.contains(QUERY_PLACEHOLDER) && !taskQuery.isNullOrBlank()) {
                    skill.stepsScript.replace(QUERY_PLACEHOLDER, taskQuery)
                } else {
                    skill.stepsScript
                }
                Log.i(TAG, "Skill hit! intent=$taskIntent pattern=\"${skill.pattern}\" -> \"$resolvedScript\"")
                return MatchedSkill(skill = skill, resolvedScript = resolvedScript)
            }
        }
        return null
    }

    companion object {
        private const val TAG = "Kriya"
        private const val QUERY_PLACEHOLDER = "{query}"

        internal fun normalizePattern(task: String, query: String?): String {
            var norm = task.trim().lowercase().replace(Regex("""\s+"""), " ")
            if (!query.isNullOrBlank()) {
                norm = norm.replace(query.trim().lowercase(), QUERY_PLACEHOLDER)
            }
            return norm
        }

        private fun isSimilarPattern(a: String, b: String): Boolean {
            if (a == b) return true
            val tokensA = a.split(" ").filter { it.isNotBlank() }.toSet()
            val tokensB = b.split(" ").filter { it.isNotBlank() }.toSet()
            if (tokensA.isEmpty() || tokensB.isEmpty()) return false
            val intersection = tokensA.intersect(tokensB).size
            val union = tokensA.union(tokensB).size
            return intersection * 100 / union >= 75
        }
    }
}
