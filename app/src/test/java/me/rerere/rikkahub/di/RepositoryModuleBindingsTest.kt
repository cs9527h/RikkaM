package me.rerere.rikkahub.di

import me.rerere.rikkahub.data.automation.RemoteTokenStore
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.annotation.KoinInternalApi

class RepositoryModuleBindingsTest {
    @OptIn(KoinInternalApi::class)
    @Test
    fun `remote token store interface is bound for remote node store injection`() {
        val registeredTypes = repositoryModule.mappings.values
            .flatMap { factory ->
                val definition = factory.beanDefinition
                listOf(definition.primaryType) + definition.secondaryTypes
            }

        assertTrue(
            "RemoteNodeStore 依赖 RemoteTokenStore 接口，模块必须按接口类型注册",
            RemoteTokenStore::class in registeredTypes,
        )
    }
}
