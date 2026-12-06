package io.github.xerootg.zunelauncher.automation

import io.github.xerootg.zunelauncher.automation.commands.Command
import io.github.xerootg.zunelauncher.automation.commands.Look
import io.github.xerootg.zunelauncher.automation.commands.Opener
import io.github.xerootg.zunelauncher.automation.commands.Openers
import java.util.concurrent.atomic.AtomicInteger

/** Stands in for the phone: answers [look] as set, and counts every look and every start. */
class FakeOpener<T : Command>(var look: Look = Look(), var answer: Fired = Fired.Done("opened")) : Opener<T> {
    val opened = AtomicInteger()
    val looked = AtomicInteger()
    override fun look(commands: List<T>): Look {
        looked.incrementAndGet()
        return look
    }
    override fun open(command: T): Fired {
        opened.incrementAndGet()
        return answer
    }
}

/** Openers that start nothing for real. */
fun noOpeners() = Openers(FakeOpener(), FakeOpener(), FakeOpener())
