package br.com.gestorcobranca.companyregistry.domain.model;

/** Motivo fechado de falha de um passo do job (nunca a mensagem da exceção, que pode trazer dado de linha). */
public enum RefreshFailure {
    SOURCE_UNAVAILABLE, SOURCE_REFUSED, SOURCE_INVALID, SOURCE_CHANGED, FILE_MISSING, FILE_SIZE, ARCHIVE_ERROR,
    ARCHIVE_MISMATCH, ZIP_INVALID, ZIP_LIMIT, STAGING_LOST, LOCK_TIMEOUT, ACTIVE_TABLE_PROTECTED, DATABASE_ERROR,
    DEADLINE, UNEXPECTED
}
