package org.happycode.karoo.lupinepiko.extension

import io.hammerhead.karooext.models.DataPoint
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.OnStreamState
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.StreamState
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.happycode.karoo.lupinepiko.domain.RideStatus

class KarooRideMotionProviderTest : ShouldSpec({

    class FakeKarooMotionClient : KarooMotionClient {
        var connectCalls = 0
        var disconnectCalls = 0
        var onConnectedCallback: ((Boolean) -> Unit)? = null
        var rideStateCallback: ((RideState) -> Unit)? = null
        var speedStreamCallback: ((OnStreamState) -> Unit)? = null
        val removedConsumerIds = mutableListOf<String>()

        override fun connect(onConnected: (Boolean) -> Unit) {
            connectCalls++
            onConnectedCallback = onConnected
        }

        override fun disconnect() {
            disconnectCalls++
        }

        override fun observeRideState(onEvent: (RideState) -> Unit): String {
            rideStateCallback = onEvent
            return "ride-state-consumer"
        }

        override fun observeSpeedStream(onEvent: (OnStreamState) -> Unit): String {
            speedStreamCallback = onEvent
            return "speed-consumer"
        }

        override fun removeConsumer(consumerId: String) {
            removedConsumerIds.add(consumerId)
        }
    }

    context("SDK model mappers") {
        should("map RideState variants to domain RideStatus") {
            // then
            RideState.Idle.toRideStatus() shouldBe RideStatus.IDLE
            RideState.Recording.toRideStatus() shouldBe RideStatus.RECORDING
            RideState.Paused(auto = true).toRideStatus() shouldBe RideStatus.PAUSED
            RideState.Paused(auto = false).toRideStatus() shouldBe RideStatus.PAUSED
        }

        should("convert streaming speed from meters per second to kmh and return null when unavailable") {
            // given
            val streamingSpeed = StreamState.Streaming(
                DataPoint(
                    dataTypeId = DataType.Type.SPEED,
                    values = mapOf(DataType.Field.SINGLE to 5.0),
                ),
            )
            val negativeSpeed = StreamState.Streaming(
                DataPoint(
                    dataTypeId = DataType.Type.SPEED,
                    values = mapOf(DataType.Field.SINGLE to -1.2),
                ),
            )
            val missingValue = StreamState.Streaming(
                DataPoint(
                    dataTypeId = DataType.Type.SPEED,
                    values = emptyMap(),
                ),
            )

            // then
            streamingSpeed.toSpeedKmh() shouldBe 18.0
            negativeSpeed.toSpeedKmh() shouldBe 0.0
            missingValue.toSpeedKmh() shouldBe null
            StreamState.Searching.toSpeedKmh() shouldBe null
            StreamState.NotAvailable.toSpeedKmh() shouldBe null
            StreamState.Idle.toSpeedKmh() shouldBe null
        }
    }

    context("KarooRideMotionProvider lifecycle") {
        should("register consumers on connect and emit ride status and speed updates") {
            // given
            val client = FakeKarooMotionClient()
            val provider = KarooRideMotionProvider(client)

            // when
            provider.start()
            provider.start()
            client.onConnectedCallback?.invoke(true)
            client.rideStateCallback?.invoke(RideState.Recording)
            client.speedStreamCallback?.invoke(
                OnStreamState(
                    StreamState.Streaming(
                        DataPoint(
                            dataTypeId = DataType.Type.SPEED,
                            values = mapOf(DataType.Field.SINGLE to 4.0),
                        ),
                    ),
                ),
            )

            // then
            client.connectCalls shouldBe 1
            provider.rideStatus.value shouldBe RideStatus.RECORDING
            provider.speedKmh.value shouldBe 14.4

            // when speed becomes unavailable
            client.speedStreamCallback?.invoke(OnStreamState(StreamState.Searching))

            // then
            provider.speedKmh.value shouldBe null
        }

        should("unregister consumers and reset state on stop or disconnect") {
            // given
            val client = FakeKarooMotionClient()
            val provider = KarooRideMotionProvider(client)
            provider.start()
            client.onConnectedCallback?.invoke(true)
            client.rideStateCallback?.invoke(RideState.Paused(auto = false))
            client.speedStreamCallback?.invoke(
                OnStreamState(
                    StreamState.Streaming(
                        DataPoint(
                            dataTypeId = DataType.Type.SPEED,
                            values = mapOf(DataType.Field.SINGLE to 2.0),
                        ),
                    ),
                ),
            )

            // when Karoo reports disconnected
            client.onConnectedCallback?.invoke(false)

            // then
            provider.rideStatus.value shouldBe RideStatus.IDLE
            provider.speedKmh.value shouldBe null
            client.removedConsumerIds.shouldContainExactlyInAnyOrder(
                "ride-state-consumer",
                "speed-consumer",
            )

            // when stopped explicitly
            provider.stop()

            // then
            client.disconnectCalls shouldBe 1
        }

        should("ignore late connect callback arriving after stop") {
            // given
            val client = FakeKarooMotionClient()
            val provider = KarooRideMotionProvider(client)

            // when
            provider.start()
            provider.stop()
            client.onConnectedCallback?.invoke(true)

            // then
            client.rideStateCallback shouldBe null
            client.speedStreamCallback shouldBe null
            client.disconnectCalls shouldBe 1
        }
    }
})
