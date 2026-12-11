package com.example.cfrivals.Models

object CFSessionCache {

    var myUser: User? = null
    var rivalUser: User? = null

    var mySubmissions: List<Submission>? = null
    var rivalSubmissions: List<Submission>? = null

    private var cachedMyHandle: String? = null
    private var cachedRivalHandle: String? = null

    fun isValidFor(
        myHandle: String,
        rivalHandle: String
    ): Boolean {
        return cachedMyHandle.equals(myHandle, ignoreCase = true) &&
                cachedRivalHandle.equals(rivalHandle, ignoreCase = true) &&
                myUser != null &&
                rivalUser != null &&
                mySubmissions != null &&
                rivalSubmissions != null
    }

    fun saveSubmissions(
        myHandle: String,
        rivalHandle: String,
        myHistory: List<Submission>,
        rivalHistory: List<Submission>
    ) {
        if (!cachedMyHandle.equals(myHandle, ignoreCase = true) ||
            !cachedRivalHandle.equals(rivalHandle, ignoreCase = true)
        ) {
            clear()
        }
        cachedMyHandle = myHandle
        cachedRivalHandle = rivalHandle
        mySubmissions = myHistory
        rivalSubmissions = rivalHistory
    }

    fun clear() {
        myUser = null
        rivalUser = null
        mySubmissions = null
        rivalSubmissions = null
        cachedMyHandle = null
        cachedRivalHandle = null
    }
}
