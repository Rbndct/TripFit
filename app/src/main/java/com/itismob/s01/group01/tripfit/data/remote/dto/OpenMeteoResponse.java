package com.itismob.s01.group01.tripfit.data.remote.dto;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/** Response payload from Open-Meteo keyless weather forecast API. */
public class OpenMeteoResponse {

    @SerializedName("daily")
    private Daily daily;

    public Daily getDaily() {
        return daily;
    }

    public static class Daily {
        @SerializedName("time")
        private List<String> time;

        @SerializedName("weathercode")
        private List<Integer> weatherCode;

        @SerializedName("temperature_2m_max")
        private List<Double> temperatureMax;

        @SerializedName("precipitation_probability_max")
        private List<Integer> precipitationProbabilityMax;

        public List<String> getTime() {
            return time;
        }

        public List<Integer> getWeatherCode() {
            return weatherCode;
        }

        public List<Double> getTemperatureMax() {
            return temperatureMax;
        }

        public List<Integer> getPrecipitationProbabilityMax() {
            return precipitationProbabilityMax;
        }
    }
}
