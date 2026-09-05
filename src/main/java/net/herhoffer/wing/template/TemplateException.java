package net.herhoffer.wing.template;

/** Thrown when a template cannot be read, written, or named. */
public class TemplateException extends RuntimeException
{
	public TemplateException(String message)
	{
		super(message);
	}

	public TemplateException(String message, Throwable cause)
	{
		super(message, cause);
	}
}
