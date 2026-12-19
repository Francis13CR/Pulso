package cr.pulso.app.data

import androidx.room.withTransaction
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.core.model.WorkoutBlock
import cr.pulso.app.core.model.WorkoutTemplate
import cr.pulso.app.data.db.PulsoDatabase
import cr.pulso.app.data.db.TemplateWithBlocks
import cr.pulso.app.data.db.WorkoutBlockEntity
import cr.pulso.app.data.db.WorkoutTemplateEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TemplateRepository(private val db: PulsoDatabase) {

    private val dao = db.templateDao()

    fun observeTemplates(): Flow<List<WorkoutTemplate>> =
        dao.observeTemplates().map { templates -> templates.map { it.toModel() } }

    suspend fun getTemplate(id: Long): WorkoutTemplate? =
        dao.getTemplate(id)?.toModel()

    suspend fun saveTemplate(template: WorkoutTemplate): Long = db.withTransaction {
        if (template.id == 0L) {
            val newId = dao.insertTemplate(WorkoutTemplateEntity(name = template.name))
            dao.insertBlocks(template.blocks.map { it.toEntity(newId) })
            newId
        } else {
            dao.deleteBlocksForTemplate(template.id)
            dao.upsertTemplate(WorkoutTemplateEntity(id = template.id, name = template.name))
            dao.insertBlocks(template.blocks.map { it.toEntity(template.id) })
            template.id
        }
    }

    suspend fun deleteTemplate(id: Long) {
        dao.deleteTemplate(id)
    }

    suspend fun duplicateTemplate(id: Long): Long? = db.withTransaction {
        val original = dao.getTemplate(id) ?: return@withTransaction null
        val newId = dao.insertTemplate(WorkoutTemplateEntity(name = "${original.template.name} (copia)"))
        val blocks = original.blocks
            .sortedWith(compareBy({ it.order }, { it.id }))
            .map { it.copy(id = 0, templateId = newId) }
        if (blocks.isNotEmpty()) dao.insertBlocks(blocks)
        newId
    }

    suspend fun seedIfNeeded(settings: SettingsRepository) {
        if (settings.current().templatesSeeded) return
        db.withTransaction {
            if (dao.countTemplates() == 0) {
                SEED_TEMPLATES.forEach { template ->
                    val id = dao.insertTemplate(WorkoutTemplateEntity(name = template.name))
                    dao.insertBlocks(template.blocks.map { it.toEntity(id) })
                }
            }
        }
        settings.update { it.copy(templatesSeeded = true) }
    }

    private fun TemplateWithBlocks.toModel(): WorkoutTemplate = WorkoutTemplate(
        id = template.id,
        name = template.name,
        blocks = blocks
            .sortedWith(compareBy({ it.order }, { it.id }))
            .map { it.toModel() },
    )

    private fun WorkoutBlockEntity.toModel(): WorkoutBlock = WorkoutBlock(
        id = id,
        order = order,
        type = BlockType.valueOf(type),
        measure = Measure.valueOf(measure),
        value = value,
        repeats = repeats,
        restEnabled = restEnabled,
        restMeasure = Measure.valueOf(restMeasure),
        restValue = restValue,
        targetType = TargetType.valueOf(targetType),
        targetLow = targetLow,
        targetHigh = targetHigh,
        hrCheckLow = hrCheckLow,
        hrCheckHigh = hrCheckHigh,
    )

    private fun WorkoutBlock.toEntity(templateId: Long): WorkoutBlockEntity = WorkoutBlockEntity(
        templateId = templateId,
        order = order,
        type = type.name,
        measure = measure.name,
        value = value,
        repeats = repeats,
        restEnabled = restEnabled,
        restMeasure = restMeasure.name,
        restValue = restValue,
        targetType = targetType.name,
        targetLow = targetLow,
        targetHigh = targetHigh,
        hrCheckLow = hrCheckLow,
        hrCheckHigh = hrCheckHigh,
    )
}
