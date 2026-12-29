package dev.echodesktop.app.telemetry

import org.slf4j.LoggerFactory

/** The debug recorder stays on the desktop: the steps of the start-up only go to the log. */
object AppTelemetry {
    fun startupStep(step: String, sinceLaunchMs: Long) = LoggerFactory.getLogger("Echo").info("Startup: {} {} ms after launch", step, sinceLaunchMs)
}
