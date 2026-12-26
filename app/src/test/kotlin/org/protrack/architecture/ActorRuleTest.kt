package org.protrack.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.identity.CurrentAccount
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.query.AccessPredicate
import org.protrack.query.WorkItemQueries
import java.nio.file.Files
import java.nio.file.Path

/**
 * Wer handelt, steht nur an einer Stelle fest, und jede Rechteabfrage über den Aufrufer nimmt den Handelnden (Spec S1-7 4.2, 4.3). Eine
 * Konto-ID gäbe einem Token die Rechte seines Menschen.
 */
class ActorRuleTest {
    private val production: JavaClasses by lazy {
        ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("org.protrack")
    }
    private val fixture: JavaClasses by lazy {
        ClassFileImporter().importPackages("org.protrack.architecture.fixture.actorrule")
    }

    @Test
    fun `only CurrentActor makes an actor`() {
        assertThat(production.contain("org.protrack.common.Actor")).isTrue()
        assertThat(ActorRules.makingActors(production)).containsExactly("org.protrack.project.CurrentActor")
    }

    @Test
    fun `outside of identity only CurrentActor reads the current account`() {
        assertThat(ActorRules.readingCurrentAccount(production)).containsExactly("org.protrack.project.CurrentActor")
    }

    @Test
    fun `every rights query takes the actor, except those about a third account`() {
        assertThat(ActorRules.queriesWithoutActor(production)).containsExactlyInAnyOrder(
            "org.protrack.project.ProjectAccess.levelsVisibleTo",
            "org.protrack.project.ProjectAccess.roleKeys",
            // Gemeinsamer Teil von `clearedLevels` und `levelsVisibleTo`, nicht von außen erreichbar.
            "org.protrack.project.internal.JdbcProjectAccess.levels",
        )
    }

    /** Verantwortliche und Benutzerfelder fragen nach einem anderen Konto, `hasRole` nach den Rollen des Auftraggebers. */
    @Test
    fun `queries about a third account have known callers`() {
        assertThat(ActorRules.callers(production, "levelsVisibleTo")).containsExactlyInAnyOrder(
            "org.protrack.workitem.internal.JdbcWorkItems",
            "org.protrack.workitem.internal.SubtreeWriter",
        )
        assertThat(ActorRules.callers(production, "roleKeys")).containsExactly("org.protrack.workflow.internal.TicketConditions")
    }

    /** Eine Rechteabfrage mit eigenem SQL sähen die Regeln oben nicht. Jede beginnt bei den Gruppen eines Kontos. */
    @Test
    fun `the rights stand in the SQL of three files`() {
        val root = Path.of(System.getProperty("protrack.rootDir")).resolve("app/src/main/kotlin")
        val groupsOfAccount = Regex("""\b(FROM|JOIN)\s+v_identity_group_member_""")
        val readers =
            Files
                .walk(root)
                .use { s -> s.toList() }
                .filter { "$it".endsWith(".kt") && groupsOfAccount.containsMatchIn(Files.readString(it)) }
                .map { "${it.fileName}" }
        assertThat(readers).containsExactlyInAnyOrder(
            "JdbcProjectAccess.kt",
            "AccessPredicateSql.kt",
            // Welche Konten die Auswahl zeigt; das sind Rechte der gezeigten Konten.
            "JdbcWorkItemSearch.kt",
        )
    }

    @Test
    fun `the rules notice a violation`() {
        val here = "org.protrack.architecture.fixture.actorrule"
        assertThat(ActorRules.makingActors(fixture)).containsExactly("$here.MakesActors")
        assertThat(ActorRules.factoryCalls(fixture)).containsExactlyInAnyOrder("human", "agents", "byReference")
        assertThat(ActorRules.readingCurrentAccount(fixture)).containsExactly("$here.ReadsTheLogin")
        assertThat(ActorRules.queriesWithoutActor(fixture)).containsExactly("$here.AsksWithAnAccountId.mayDo")
        assertThat(ActorRules.callers(fixture, "roleKeys")).containsExactly("$here.AsksAboutAThirdAccount")
    }
}

/** Jede Regel nennt die Stellen, die sie betrifft; der Test vergleicht sie mit den erlaubten. */
private object ActorRules {
    private val ACTOR = setOf(Actor::class.java.name, Actor.Companion::class.java.name)
    private val QUERIES = setOf(ProjectAccess::class.java.name, AccessPredicate::class.java.name, WorkItemQueries::class.java.name)

    fun makingActors(classes: JavaClasses): Set<String> = classes.filter { factoryAccesses(it).isNotEmpty() }.outermost()

    /** Namen der Methoden, die einen Handelnden erzeugen, bei einer Referenz der Name der umgebenden. */
    fun factoryCalls(classes: JavaClasses): Set<String> =
        classes
            .flatMap(::factoryAccesses)
            .map { access ->
                val isGenerated = '$' in access.originOwner.name.substringAfterLast('.')
                if (isGenerated) access.originOwner.name.split('$')[1] else access.origin.name.substringBefore('$')
            }.toSet()

    fun readingCurrentAccount(classes: JavaClasses): Set<String> =
        classes
            .filter { !it.packageName.startsWith("org.protrack.identity") }
            .filter { c -> c.codeUnitAccessesFromSelf.any { it.targetOwner.name == CurrentAccount::class.java.name } }
            .outermost()

    /** Wer eine Aktion nennt, fragt nach einem Recht; dazu alles in den drei Schnittstellen der Rechteabfrage. */
    fun queriesWithoutActor(classes: JavaClasses): Set<String> =
        classes
            .flatMap { it.methods }
            .filter { '$' !in it.name }
            .filter { m -> m.owner.name in QUERIES || m.rawParameterTypes.any { it.name == PermissionAction::class.java.name } }
            .filter { m -> m.rawParameterTypes.none { it.name == Actor::class.java.name } }
            .map { "${it.owner.name}.${it.name}" }
            .toSet()

    fun callers(
        classes: JavaClasses,
        query: String,
    ): Set<String> =
        classes
            .filter { c ->
                c.codeUnitAccessesFromSelf.any { it.target.name == query && it.targetOwner.isAssignableTo(ProjectAccess::class.java) }
            }.outermost()

    private fun factoryAccesses(from: JavaClass): List<JavaCodeUnitAccess<*>> =
        if (from.name in ACTOR) {
            emptyList()
        } else {
            from.codeUnitAccessesFromSelf.filter { it.targetOwner.name in ACTOR && it.target.name in setOf("human", "agent") }
        }

    private fun List<JavaClass>.outermost() = map { it.name.substringBefore('$') }.toSet()
}
