package org.protrack.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess
import com.tngtech.archunit.core.domain.JavaModifier
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.identity.Account
import org.protrack.identity.CurrentAccount
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.query.AccessPredicate
import org.protrack.query.WorkItemQueries
import org.springframework.security.core.context.SecurityContextHolder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.relativeTo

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

    /** Das Admin-Kennzeichen zählt nie für einen Token; wer es am Konto liest, muss vorher wissen, dass ein Mensch handelt. */
    @Test
    fun `outside of identity the admin flag of an account is read in four places`() {
        assertThat(ActorRules.readingAdminFlag(production)).containsExactlyInAnyOrder(
            "org.protrack.project.CurrentActor",
            "org.protrack.web.SecurityConfig",
            "org.protrack.workflow.internal.JdbcWorkflows",
            "org.protrack.workitem.internal.JdbcFieldMigrations",
        )
    }

    @Test
    fun `only identity and web touch the security context`() {
        val readers = ActorRules.readingSecurityContext(production)
        assertThat(readers).isNotEmpty()
        assertThat(readers).allMatch { it.startsWith("org.protrack.identity.") || it.startsWith("org.protrack.web.") }
    }

    /**
     * Eine Rechteabfrage mit eigenem SQL sähen die Regeln oben nicht. Jede beginnt bei den Gruppen eines Kontos oder bei dem, was ein Token
     * darf; gesucht ist der bloße Name dieser Views, auch in Kommentaren.
     */
    @Test
    fun `the views behind the rights have known readers`() {
        val main = Path.of(System.getProperty("protrack.rootDir")).resolve("app/src/main")
        assertThat(ActorRules.naming("v_identity_group_member_", main)).containsExactlyInAnyOrder(
            "kotlin/org/protrack/project/internal/JdbcProjectAccess.kt",
            "kotlin/org/protrack/query/internal/AccessPredicateSql.kt",
            // Welche Konten die Auswahl zeigt; das sind Rechte der gezeigten Konten.
            "kotlin/org/protrack/query/internal/JdbcWorkItemSearch.kt",
            // Nur der Kommentar nennt sie.
            "kotlin/org/protrack/project/ProjectAccess.kt",
            "resources/db/migration/identity/V0010__identity_views_v1.sql",
        )
        assertThat(ActorRules.naming("v_project_token_grant_", main)).containsExactlyInAnyOrder(
            "kotlin/org/protrack/project/internal/JdbcProjectAccess.kt",
            "kotlin/org/protrack/query/internal/AccessPredicateSql.kt",
            "resources/db/migration/project/V0029__project_access_tokens.sql",
        )
    }

    @Test
    fun `the rules notice a violation`() {
        val here = "org.protrack.architecture.fixture.actorrule"
        assertThat(ActorRules.makingActors(fixture)).containsExactly("$here.MakesActors")
        assertThat(ActorRules.factoryCalls(fixture)).containsExactlyInAnyOrder("human", "agents", "byReference")
        assertThat(ActorRules.readingCurrentAccount(fixture)).containsExactly("$here.ReadsTheLogin")
        assertThat(ActorRules.queriesWithoutActor(fixture))
            .containsExactlyInAnyOrder("$here.AsksWithAnAccountId.mayDo", "$here.AsksInAnInternalMethod.mayDoInternally")
        assertThat(ActorRules.readingAdminFlag(fixture)).containsExactly("$here.ReadsTheAdminFlag")
        assertThat(ActorRules.adminFlagReads(fixture)).containsExactlyInAnyOrder("direct", "byReference", "byDestructuring")
        assertThat(ActorRules.readingSecurityContext(fixture)).containsExactly("$here.ReadsTheSecurityContext")
        val sources = Path.of(System.getProperty("protrack.rootDir")).resolve("app/src/test/kotlin/org/protrack/architecture/fixture")
        assertThat(ActorRules.naming("V_IDENTITY_GROUP_MEMBER_", sources)).containsExactly("actorrule/BreaksActorRules.kt")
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
            .map(::enclosingMethod)
            .toSet()

    fun readingCurrentAccount(classes: JavaClasses): Set<String> =
        classes
            .outsideOfIdentity()
            .filter { c -> c.codeUnitAccessesFromSelf.any { it.targetOwner.name == CurrentAccount::class.java.name } }
            .outermost()

    fun readingAdminFlag(classes: JavaClasses): Set<String> =
        classes.outsideOfIdentity().filter { adminFlagAccesses(it).isNotEmpty() }.outermost()

    fun adminFlagReads(classes: JavaClasses): Set<String> = classes.flatMap(::adminFlagAccesses).map(::enclosingMethod).toSet()

    /** Zerlegen in Bestandteile ruft `component5` statt des Lesers. */
    private fun adminFlagAccesses(from: JavaClass): List<JavaCodeUnitAccess<*>> =
        from.codeUnitAccessesFromSelf.filter {
            it.targetOwner.name == Account::class.java.name && it.target.name in setOf("isAdmin", "component5")
        }

    fun readingSecurityContext(classes: JavaClasses): Set<String> =
        classes
            .filter { c -> c.codeUnitAccessesFromSelf.any { it.targetOwner.name == SecurityContextHolder::class.java.name } }
            .outermost()

    /** Quelltexte unter [root], die [name] irgendwo nennen, gleich in welcher Schreibweise, mit Pfad ab [root]. */
    fun naming(
        name: String,
        root: Path,
    ): List<String> =
        Files
            .walk(root)
            .use { s -> s.toList() }
            .filter { it.extension in setOf("kt", "sql") && Files.readString(it).contains(name, ignoreCase = true) }
            .map { it.relativeTo(root).invariantSeparatorsPathString }

    /** Wer eine Aktion nennt, fragt nach einem Recht; dazu alles in den drei Schnittstellen der Rechteabfrage. */
    fun queriesWithoutActor(classes: JavaClasses): Set<String> =
        classes
            .flatMap { it.methods }
            .filterNot { m -> JavaModifier.SYNTHETIC in m.modifiers || "\$default" in m.name || "\$lambda" in m.name }
            .filter { m -> m.owner.name in QUERIES || m.rawParameterTypes.any { it.name == PermissionAction::class.java.name } }
            .filter { m -> m.rawParameterTypes.none { it.name == Actor::class.java.name } }
            // Kotlin hängt an `internal` Methoden den Namen des Moduls: `name$app`.
            .map { "${it.owner.name}.${it.name.substringBefore('$')}" }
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

    /** Bei einer Referenz oder einem Lambda in eigener Klasse der Name der umgebenden Methode. */
    private fun enclosingMethod(access: JavaCodeUnitAccess<*>): String {
        val isGenerated = '$' in access.originOwner.name.substringAfterLast('.')
        return if (isGenerated) access.originOwner.name.split('$')[1] else access.origin.name.substringBefore('$')
    }

    private fun JavaClasses.outsideOfIdentity() = filter { !it.packageName.startsWith("org.protrack.identity") }

    private fun List<JavaClass>.outermost() = map { it.name.substringBefore('$') }.toSet()
}
